import { Hono } from 'hono';
import type { AppEnv, Auth } from '../auth.ts';
import type { DatabaseSync } from 'node:sqlite';
import { resolve } from 'node:path';
import type { Config } from '../config.ts';
import { HttpError } from '../http.ts';
import { youtubeIdFrom } from './ytdlp.ts';
import { sendFileRange } from '../stream/range.ts';
import type { Downloader } from './queue.ts';

/** Descargar de YouTube (solo administradores) y servir los videoclips. */
export function downloadRoutes(db: DatabaseSync, config: Config, auth: Auth, downloader: Downloader): Hono<AppEnv> {
  const r = new Hono<AppEnv>();
  r.use('/tracks/:id/video', auth.requireUser);
  /** Videoclip (sin sonido) de una canción: cualquiera con sesión. */
  r.get('/tracks/:id/video', async (c) => {
    const v = db.prepare('SELECT path FROM videos WHERE track_id = ?').get(c.req.param('id')) as { path: string } | undefined;
    if (!v) throw new HttpError(404, 'Esta canción no tiene videoclip.');
    return sendFileRange(resolve(config.dataDir, v.path), c.req.header('range'), { 'content-type': 'video/mp4', 'cache-control': 'private, max-age=604800' });
  });

  for (const p of ['/downloads', '/downloads/*', '/admin/downloads', '/admin/downloads/*']) r.use(p, auth.requireUser, auth.requireAdmin);

  r.post('/downloads', async (c) => {
    const body = (await c.req.json().catch(() => null)) as { deezerTrackId?: unknown } | null;
    const id = body?.deezerTrackId;
    if (typeof id !== 'number' || !Number.isSafeInteger(id) || id <= 0) throw new HttpError(400, 'Falta la canción (deezerTrackId).');
    return c.json(await downloader.request(id, c.get('user').id), 202);
  });

  r.get('/downloads/:id', (c) => {
    const job = downloader.get(c.req.param('id'));
    if (!job) throw new HttpError(404, 'No existe esa descarga.');
    return c.json(job);
  });

  r.get('/admin/downloads', (c) => c.json({ items: downloader.list() }));
  /** Cambiar el audio de una descarga por el de otro vídeo de YouTube (enlace o id). */
  r.post('/admin/downloads/:id/replace', async (c) => {
    const body = (await c.req.json().catch(() => null)) as { youtube?: unknown } | null;
    const videoId = typeof body?.youtube === 'string' ? youtubeIdFrom(body.youtube) : null;
    if (!videoId) throw new HttpError(400, 'Pega un enlace de YouTube.');
    return c.json(downloader.replace(c.req.param('id'), videoId), 202);
  });
  /** Poner como videoclip un vídeo concreto (se comprueba por el sonido) o quitarlo. */
  r.post('/admin/downloads/:id/video', async (c) => {
    const body = (await c.req.json().catch(() => null)) as { youtube?: unknown } | null;
    const videoId = typeof body?.youtube === 'string' ? youtubeIdFrom(body.youtube) : null;
    if (!videoId) throw new HttpError(400, 'Pega un enlace de YouTube.');
    return c.json(downloader.setClip(c.req.param('id'), videoId), 202);
  });
  r.delete('/admin/downloads/:id/video', async (c) => {
    await downloader.removeClip(c.req.param('id'));
    return c.body(null, 204);
  });

  r.delete('/admin/downloads/:id', async (c) => {
    await downloader.remove(c.req.param('id'));
    return c.body(null, 204);
  });
  return r;
}
