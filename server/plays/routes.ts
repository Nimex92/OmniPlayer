import { Hono } from 'hono';
import type { DatabaseSync } from 'node:sqlite';
import { readJson, type AppEnv, type Auth } from '../auth.ts';
import { HttpError, int, str } from '../http.ts';

/** Registro de escuchas: base de «seguir por donde iba», el historial y las recomendaciones (fases 2 y 3). */
export function playRoutes(db: DatabaseSync, auth: Auth): Hono<AppEnv> {
  const r = new Hono<AppEnv>();

  r.post('/plays', auth.requireUser, async (c) => {
    const b = await readJson(c);
    const trackId = str(b.trackId, 'trackId', { max: 64 });
    const startedAt = int(b.startedAt, 'startedAt', { min: 0 });
    const client = str(b.client ?? 'web', 'client', { max: 32 });
    if (!db.prepare('SELECT 1 FROM tracks WHERE id = ?').get(trackId)) throw new HttpError(404, 'No existe esa canción.');
    const res = db.prepare('INSERT INTO plays (user_id, track_id, started_at, client) VALUES (?, ?, ?, ?)').run(c.get('user').id, trackId, startedAt, client);
    return c.json({ id: Number(res.lastInsertRowid) });
  });

  r.patch('/plays/:id', auth.requireUser, async (c) => {
    const b = await readJson(c);
    const msPlayed = int(b.msPlayed, 'msPlayed', { min: 0, max: 24 * 3_600_000 });
    const completed = b.completed === true ? 1 : 0;
    const res = db.prepare('UPDATE plays SET ms_played = ?, completed = ? WHERE id = ? AND user_id = ?').run(msPlayed, completed, Number(c.req.param('id')), c.get('user').id);
    if (res.changes === 0) throw new HttpError(404, 'No existe esa escucha.');
    return c.body(null, 204);
  });

  return r;
}
