import { Hono } from 'hono';
import { appendFile, readdir, readFile, rm, stat, writeFile } from 'node:fs/promises';
import { join } from 'node:path';
import type { DatabaseSync } from 'node:sqlite';
import type { Config } from '../config.ts';
import { readJson, type AppEnv, type Auth } from '../auth.ts';
import { HttpError, int, str } from '../http.ts';
import { sha256 } from '../security.ts';
import { placeUpload } from './placement.ts';

export const MAX_CHUNK = 8 * 1024 * 1024;
const MAX_FILE = 4 * 1024 ** 3;
const STALE_MS = 7 * 86_400_000;

interface UploadMeta {
  id: string;
  userId: string;
  name: string;
  relativePath: string;
  size: number;
  createdAt: number;
}

/** Borra las subidas a medias de hace más de 7 días. */
export async function cleanStaleUploads(config: Config, now = Date.now()): Promise<void> {
  for (const f of await readdir(config.uploadDir).catch(() => [] as string[])) {
    const p = join(config.uploadDir, f);
    const s = await stat(p).catch(() => null);
    if (s && now - s.mtimeMs > STALE_MS) await rm(p, { force: true });
  }
}

/** Subidas por trozos y reanudables: POST para empezar (o retomar), PUT por trozo, POST …/complete para colocarla. */
export function uploadRoutes(db: DatabaseSync, config: Config, auth: Auth, now: () => number): Hono<AppEnv> {
  const r = new Hono<AppEnv>();
  r.use('/admin/uploads', auth.requireUser, auth.requireAdmin);
  r.use('/admin/uploads/*', auth.requireUser, auth.requireAdmin);

  const paths = (id: string) => ({ part: join(config.uploadDir, `${id}.part`), meta: join(config.uploadDir, `${id}.json`) });
  const received = async (id: string) => (await stat(paths(id).part).catch(() => null))?.size ?? 0;
  const load = async (id: string, userId: string): Promise<UploadMeta> => {
    if (!/^[\w-]{20,64}$/.test(id)) throw new HttpError(404, 'No existe esa subida.');
    const meta = await readFile(paths(id).meta, 'utf8').then((s) => JSON.parse(s) as UploadMeta).catch(() => null);
    if (!meta || meta.userId !== userId) throw new HttpError(404, 'No existe esa subida.');
    return meta;
  };
  const discard = async (id: string) => {
    const p = paths(id);
    await Promise.all([rm(p.part, { force: true }), rm(p.meta, { force: true })]);
  };

  r.post('/admin/uploads', async (c) => {
    const b = await readJson(c);
    const name = str(b.name, 'name', { max: 255 });
    const relativePath = str(b.relativePath, 'relativePath', { max: 1024 });
    const size = int(b.size, 'size', { min: 1, max: MAX_FILE });
    const userId = c.get('user').id;
    // El mismo archivo del mismo administrador se retoma donde se quedó.
    const id = sha256(`${userId}\n${relativePath}\n${size}`).slice(0, 32);
    const p = paths(id);
    const existing = await readFile(p.meta, 'utf8').catch(() => null);
    if (!existing) {
      const meta: UploadMeta = { id, userId, name, relativePath, size, createdAt: now() };
      await writeFile(p.meta, JSON.stringify(meta));
      await writeFile(p.part, new Uint8Array());
    }
    return c.json({ id, received: await received(id) });
  });

  r.put('/admin/uploads/:id', async (c) => {
    const meta = await load(c.req.param('id'), c.get('user').id);
    const offset = int(c.req.query('offset'), 'offset', { min: 0 });
    if (Number(c.req.header('content-length') ?? 0) > MAX_CHUNK) throw new HttpError(413, 'El trozo es demasiado grande.');
    const chunk = new Uint8Array(await c.req.arrayBuffer());
    if (chunk.length > MAX_CHUNK) throw new HttpError(413, 'El trozo es demasiado grande.');
    const have = await received(meta.id);
    if (offset !== have) throw new HttpError(409, 'El trozo no va en esa posición.', { received: have });
    if (have + chunk.length > meta.size) throw new HttpError(400, 'Se ha recibido más de lo anunciado.');
    await appendFile(paths(meta.id).part, chunk);
    return c.json({ received: have + chunk.length });
  });

  r.post('/admin/uploads/:id/complete', async (c) => {
    const meta = await load(c.req.param('id'), c.get('user').id);
    const have = await received(meta.id);
    if (have !== meta.size) throw new HttpError(409, 'Falta parte del archivo.', { received: have });
    try {
      return c.json(await placeUpload(db, config, paths(meta.id).part, meta.name));
    } finally {
      await discard(meta.id);
    }
  });

  r.delete('/admin/uploads/:id', async (c) => {
    const meta = await load(c.req.param('id'), c.get('user').id);
    await discard(meta.id);
    return c.body(null, 204);
  });

  return r;
}
