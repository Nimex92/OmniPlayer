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
    const userId = c.get('user').id;
    const msPlayed = b.msPlayed === undefined ? 0 : int(b.msPlayed, 'msPlayed', { min: 0, max: 24 * 3_600_000 });
    const completed = b.completed === true ? 1 : 0;
    if (b.clientPlayId === undefined) {
      const res = db.prepare('INSERT INTO plays (user_id, track_id, started_at, client, ms_played, completed) VALUES (?, ?, ?, ?, ?, ?)').run(userId, trackId, startedAt, client, msPlayed, completed);
      return c.json({ id: Number(res.lastInsertRowid) });
    }
    // Reenviable: el mismo clientPlayId del mismo usuario es la misma escucha (se queda con lo más avanzado).
    const clientPlayId = str(b.clientPlayId, 'clientPlayId', { max: 64 });
    if (!/^[\w-]+$/.test(clientPlayId)) throw new HttpError(400, 'El campo «clientPlayId» solo admite letras, números, «_» y «-».');
    db.prepare(
      `INSERT INTO plays (user_id, track_id, started_at, client, ms_played, completed, client_play_id) VALUES (?, ?, ?, ?, ?, ?, ?)
       ON CONFLICT(user_id, client_play_id) WHERE client_play_id IS NOT NULL
       DO UPDATE SET ms_played = max(ms_played, excluded.ms_played), completed = max(completed, excluded.completed)`,
    ).run(userId, trackId, startedAt, client, msPlayed, completed, clientPlayId);
    const row = db.prepare('SELECT id FROM plays WHERE user_id = ? AND client_play_id = ?').get(userId, clientPlayId) as { id: number };
    return c.json({ id: row.id });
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
