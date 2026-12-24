import { Hono } from 'hono';
import { randomBytes } from 'node:crypto';
import { readFile, rename, rm } from 'node:fs/promises';
import { join } from 'node:path';
import type { DatabaseSync } from 'node:sqlite';
import type { Config } from '../config.ts';
import { readJson, type AppEnv, type Auth } from '../auth.ts';
import { imageFormat, makeAvatar } from '../ffmpeg.ts';
import { HttpError, str } from '../http.ts';
import { playlistStore } from '../me/playlists.ts';
import { COUNTED } from '../recs/data.ts';

const MAX_AVATAR = 10 * 1024 * 1024;
const MONTH = 30 * 86_400_000;
const TOO_BIG = 'La foto no puede pasar de 10 MB.';

/** Lee el cuerpo entero sin pasar de `max` bytes (la cabecera content-length puede faltar o mentir). */
async function readCapped(body: ReadableStream<Uint8Array> | null, max: number): Promise<Uint8Array> {
  if (!body) return new Uint8Array(0);
  const chunks: Uint8Array[] = [];
  let total = 0;
  const reader = body.getReader();
  for (;;) {
    const { done, value } = await reader.read();
    if (done) break;
    total += value.length;
    if (total > max) {
      await reader.cancel();
      throw new HttpError(413, TOO_BIG);
    }
    chunks.push(value);
  }
  return Buffer.concat(chunks);
}

/** Perfil propio (nombre, foto, contadores) y perfil de otras personas (sin correo ni escuchas). */
export function profileRoutes(db: DatabaseSync, config: Config, auth: Auth, now: () => number): Hono<AppEnv> {
  const r = new Hono<AppEnv>();
  r.use('/me/profile', auth.requireUser);
  r.use('/me/avatar', auth.requireUser);
  r.use('/users/*', auth.requireUser);

  const avatarPath = (id: string) => join(config.avatarDir, `${id}.jpg`);
  const lists = playlistStore(db);
  const publicCount = (id: string) => lists.publicOf(id).length;

  const myProfile = (id: string) => {
    const u = db.prepare('SELECT id, email, name, avatar_updated_at FROM users WHERE id = ?').get(id) as {
      id: string; email: string; name: string; avatar_updated_at: number | null;
    };
    const { n } = db
      .prepare(`SELECT COUNT(*) AS n FROM plays p WHERE p.user_id = ? AND ${COUNTED} AND p.started_at >= ?`)
      .get(id, now() - MONTH) as { n: number };
    return { id: u.id, name: u.name, avatarVersion: u.avatar_updated_at, email: u.email, publicPlaylistCount: publicCount(id), playsThisMonth: n };
  };

  r.get('/me/profile', (c) => c.json({ profile: myProfile(c.get('user').id) }));

  r.patch('/me/profile', async (c) => {
    const name = str((await readJson(c)).name, 'nombre', { max: 80 });
    const id = c.get('user').id;
    db.prepare('UPDATE users SET name = ? WHERE id = ?').run(name, id);
    return c.json({ profile: myProfile(id) });
  });

  r.put('/me/avatar', async (c) => {
    const id = c.get('user').id;
    if (!(c.req.header('content-type') ?? '').toLowerCase().startsWith('image/')) throw new HttpError(400, 'Usa una foto JPEG, PNG, WebP o GIF.');
    const declared = Number(c.req.header('content-length'));
    if (Number.isFinite(declared) && declared > MAX_AVATAR) throw new HttpError(413, TOO_BIG);
    const bytes = await readCapped(c.req.raw.body, MAX_AVATAR);
    if (!imageFormat(bytes)) throw new HttpError(400, 'Usa una foto JPEG, PNG, WebP o GIF.');
    const tmp = join(config.avatarDir, `${id}.${randomBytes(6).toString('hex')}.tmp`);
    try {
      try {
        await makeAvatar(bytes, tmp);
      } catch {
        throw new HttpError(400, 'No se ha podido leer la foto.');
      }
      await rename(tmp, avatarPath(id));
    } catch (e) {
      await rm(tmp, { force: true });
      throw e;
    }
    db.prepare('UPDATE users SET avatar_updated_at = ? WHERE id = ?').run(now(), id);
    return c.json({ profile: myProfile(id) });
  });

  r.delete('/me/avatar', async (c) => {
    const id = c.get('user').id;
    await rm(avatarPath(id), { force: true });
    db.prepare('UPDATE users SET avatar_updated_at = NULL WHERE id = ?').run(id);
    return c.json({ profile: myProfile(id) });
  });

  const activeUser = (id: string) => {
    const u = db.prepare('SELECT id, name, avatar_updated_at FROM users WHERE id = ? AND disabled = 0').get(id) as
      | { id: string; name: string; avatar_updated_at: number | null }
      | undefined;
    if (!u) throw new HttpError(404, 'No existe esa persona.');
    return u;
  };

  r.get('/users/:id', (c) => {
    const u = activeUser(c.req.param('id'));
    const playlists = lists.publicOf(u.id).map((p) => lists.summary(p, c.get('user').id));
    return c.json({ profile: { id: u.id, name: u.name, avatarVersion: u.avatar_updated_at, publicPlaylistCount: playlists.length, playlists } });
  });

  r.get('/users/:id/avatar', async (c) => {
    const id = c.req.param('id');
    const u = db.prepare('SELECT avatar_updated_at FROM users WHERE id = ? AND disabled = 0').get(id) as { avatar_updated_at: number | null } | undefined;
    if (!u || u.avatar_updated_at === null) throw new HttpError(404, 'No hay foto.');
    const data = await readFile(avatarPath(id)).catch(() => null);
    if (!data) throw new HttpError(404, 'No hay foto.');
    return new Response(data, {
      headers: { 'content-type': 'image/jpeg', 'cache-control': 'private, max-age=31536000, immutable' },
    });
  });

  return r;
}
