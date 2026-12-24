import { Hono } from 'hono';
import type { AppEnv, Auth } from '../auth.ts';
import { HttpError } from '../http.ts';
import type { Downloader } from './queue.ts';

/** Descargar de YouTube (solo administradores). */
export function downloadRoutes(auth: Auth, downloader: Downloader): Hono<AppEnv> {
  const r = new Hono<AppEnv>();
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

  r.delete('/admin/downloads/:id', async (c) => {
    await downloader.remove(c.req.param('id'));
    return c.body(null, 204);
  });
  return r;
}
