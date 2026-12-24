import { Hono } from 'hono';
import type { DatabaseSync } from 'node:sqlite';
import { readJson, type AppEnv, type Auth } from '../auth.ts';
import { HttpError, int, str } from '../http.ts';
import { newId } from '../security.ts';
import { toTrack, TRACK_COLS, type TrackViewRow } from '../library/routes.ts';
import { playlistStore, type PlaylistRow } from './playlists.ts';
import type { Playback, Repeat, Track } from '../../src/api/types.ts';

const MAX_QUEUE = 1000;
const MAX_ADD = 500;
const REPEATS: Repeat[] = ['off', 'all', 'one'];

/**
 * Lo de cada usuario (fase 2): me gusta, listas propias y «seguir por donde iba».
 * Todo cuelga de la sesión: nadie puede ver ni tocar lo de otro (lo ajeno responde 404, como si no existiera).
 */
export function meRoutes(db: DatabaseSync, auth: Auth, now: () => number = Date.now): Hono<AppEnv> {
  const r = new Hono<AppEnv>();
  r.use('/me/likes', auth.requireUser);
  r.use('/me/likes/*', auth.requireUser);
  r.use('/me/playlists', auth.requireUser);
  r.use('/me/playlists/*', auth.requireUser);
  r.use('/me/saved-playlists', auth.requireUser);
  r.use('/me/saved-playlists/*', auth.requireUser);
  r.use('/playlists/*', auth.requireUser);
  r.use('/me/playback', auth.requireUser);

  const cols = TRACK_COLS.split(', ').map((c) => `v.${c}`).join(', ');
  const trackExists = (id: string) => !!db.prepare('SELECT 1 FROM tracks WHERE id = ?').get(id);
  const trackIdParam = (v: string) => {
    if (!/^[0-9a-f]{32}$/.test(v) || !trackExists(v)) throw new HttpError(404, 'No existe esa canción.');
    return v;
  };

  // ── Me gusta ────────────────────────────────────────────────────────────────

  r.get('/me/likes', (c) => {
    const rows = db.prepare('SELECT track_id FROM likes WHERE user_id = ?').all(c.get('user').id) as { track_id: string }[];
    return c.json({ trackIds: rows.map((x) => x.track_id) });
  });

  r.get('/me/likes/tracks', (c) => {
    const rows = db
      .prepare(`SELECT ${cols} FROM likes l JOIN tracks_view v ON v.id = l.track_id WHERE l.user_id = ? AND v.available = 1 ORDER BY l.liked_at DESC, l.rowid DESC`)
      .all(c.get('user').id) as unknown as TrackViewRow[];
    return c.json({ tracks: rows.map(toTrack) });
  });

  r.put('/me/likes/:trackId', (c) => {
    const id = trackIdParam(c.req.param('trackId'));
    db.prepare('INSERT OR IGNORE INTO likes (user_id, track_id, liked_at) VALUES (?, ?, ?)').run(c.get('user').id, id, now());
    return c.body(null, 204);
  });

  r.delete('/me/likes/:trackId', (c) => {
    db.prepare('DELETE FROM likes WHERE user_id = ? AND track_id = ?').run(c.get('user').id, c.req.param('trackId'));
    return c.body(null, 204);
  });

  // ── Listas ──────────────────────────────────────────────────────────────────

  const store = playlistStore(db);
  const { own } = store;
  const detail = (p: PlaylistRow, viewerId: string) => store.detail(p, viewerId);
  const touch = (id: string) => db.prepare('UPDATE playlists SET updated_at = ? WHERE id = ?').run(now(), id);
  const name = (v: unknown) => str(v, 'name', { max: 100 });

  r.get('/me/playlists', (c) => {
    const me = c.get('user').id;
    return c.json({ items: store.ownList(me).map((p) => store.summary(p, me)) });
  });

  r.post('/me/playlists', async (c) => {
    const b = await readJson(c);
    const me = c.get('user').id;
    const id = newId();
    db.prepare('INSERT INTO playlists (id, user_id, name, created_at, updated_at) VALUES (?, ?, ?, ?, ?)').run(id, me, name(b.name), now(), now());
    return c.json({ playlist: store.summary(own(me, id), me) }, 201);
  });

  r.get('/me/playlists/:id', (c) => c.json({ playlist: detail(own(c.get('user').id, c.req.param('id')), c.get('user').id) }));

  r.patch('/me/playlists/:id', async (c) => {
    const p = own(c.get('user').id, c.req.param('id'));
    const b = await readJson(c);
    const hasName = b.name !== undefined;
    const hasPublic = b.isPublic !== undefined;
    if (!hasName && !hasPublic) throw new HttpError(400, 'Indica el nombre o si es pública.');
    if (hasPublic && typeof b.isPublic !== 'boolean') throw new HttpError(400, 'El campo «isPublic» tiene que ser verdadero o falso.');
    const n = hasName ? name(b.name) : p.name;
    db.exec('BEGIN');
    try {
      if (hasName) db.prepare('UPDATE playlists SET name = ?, updated_at = ? WHERE id = ?').run(n, now(), p.id);
      if (hasPublic) {
        db.prepare('UPDATE playlists SET is_public = ? WHERE id = ?').run(b.isPublic ? 1 : 0, p.id);
        if (!b.isPublic) db.prepare('DELETE FROM saved_playlists WHERE playlist_id = ?').run(p.id);
      }
      db.exec('COMMIT');
    } catch (e) {
      db.exec('ROLLBACK');
      throw e;
    }
    return c.json({ playlist: store.summary(own(c.get('user').id, p.id), c.get('user').id) });
  });

  r.delete('/me/playlists/:id', (c) => {
    const p = own(c.get('user').id, c.req.param('id'));
    db.prepare('DELETE FROM playlists WHERE id = ?').run(p.id);
    return c.body(null, 204);
  });

  r.post('/me/playlists/:id/tracks', async (c) => {
    const p = own(c.get('user').id, c.req.param('id'));
    const b = await readJson(c);
    if (!Array.isArray(b.trackIds) || b.trackIds.length === 0 || b.trackIds.length > MAX_ADD) {
      throw new HttpError(400, `Indica entre 1 y ${MAX_ADD} canciones.`);
    }
    const ids = b.trackIds.map((x, i) => str(x, `trackIds[${i}]`, { max: 64 }));
    for (const id of ids) if (!trackExists(id)) throw new HttpError(404, 'No existe esa canción.');
    const { last } = db.prepare('SELECT COALESCE(MAX(position), -1) AS last FROM playlist_entries WHERE playlist_id = ?').get(p.id) as { last: number };
    const add = db.prepare('INSERT INTO playlist_entries (playlist_id, track_id, position, added_at) VALUES (?, ?, ?, ?)');
    const at = now();
    db.exec('BEGIN');
    try {
      ids.forEach((id, i) => add.run(p.id, id, last + 1 + i, at));
      touch(p.id);
      db.exec('COMMIT');
    } catch (e) {
      db.exec('ROLLBACK');
      throw e;
    }
    return c.json({ playlist: detail(own(c.get('user').id, p.id), c.get('user').id) });
  });

  r.delete('/me/playlists/:id/entries/:entryId', (c) => {
    const p = own(c.get('user').id, c.req.param('id'));
    const res = db.prepare('DELETE FROM playlist_entries WHERE id = ? AND playlist_id = ?').run(Number(c.req.param('entryId')), p.id);
    if (res.changes === 0) throw new HttpError(404, 'Esa canción no está en la lista.');
    touch(p.id);
    return c.json({ playlist: detail(own(c.get('user').id, p.id), c.get('user').id) });
  });

  /** Orden nuevo: todas las entradas de la lista, cada una una vez (también las no disponibles ahora). */
  r.put('/me/playlists/:id/order', async (c) => {
    const p = own(c.get('user').id, c.req.param('id'));
    const b = await readJson(c);
    const current = (db.prepare('SELECT id FROM playlist_entries WHERE playlist_id = ? ORDER BY position, id').all(p.id) as { id: number }[]).map((x) => x.id);
    const visible = new Set(detail(p, c.get('user').id).entries.map((e) => e.id));
    if (!Array.isArray(b.entryIds)) throw new HttpError(400, 'Falta el campo «entryIds».');
    const wanted = b.entryIds.map((x, i) => int(x, `entryIds[${i}]`));
    // Las entradas que ahora no se ven (canción no disponible) conservan su sitio relativo al final.
    const hidden = current.filter((id) => !visible.has(id));
    const full = [...wanted, ...hidden];
    if (new Set(wanted).size !== wanted.length || full.length !== current.length || !full.every((id) => current.includes(id))) {
      throw new HttpError(400, 'El orden tiene que incluir todas las canciones de la lista, una vez cada una.');
    }
    const set = db.prepare('UPDATE playlist_entries SET position = ? WHERE id = ?');
    db.exec('BEGIN');
    try {
      full.forEach((id, i) => set.run(i, id));
      touch(p.id);
      db.exec('COMMIT');
    } catch (e) {
      db.exec('ROLLBACK');
      throw e;
    }
    return c.json({ playlist: detail(own(c.get('user').id, p.id), c.get('user').id) });
  });

  // ── Listas públicas y guardadas ─────────────────────────────────────────────

  r.get('/playlists/:id', (c) => {
    const me = c.get('user').id;
    return c.json({ playlist: detail(store.readable(me, c.req.param('id')), me) });
  });

  r.get('/me/saved-playlists', (c) => {
    const me = c.get('user').id;
    return c.json({ items: store.savedBy(me).map((p) => store.summary(p, me)) });
  });

  r.put('/me/saved-playlists/:id', (c) => {
    const me = c.get('user').id;
    const p = store.readable(me, c.req.param('id'));
    if (p.user_id === me) throw new HttpError(400, 'Tu propia lista ya está en tu biblioteca.');
    db.prepare('INSERT OR IGNORE INTO saved_playlists (user_id, playlist_id, saved_at) VALUES (?, ?, ?)').run(me, p.id, now());
    return c.body(null, 204);
  });

  r.delete('/me/saved-playlists/:id', (c) => {
    db.prepare('DELETE FROM saved_playlists WHERE user_id = ? AND playlist_id = ?').run(c.get('user').id, c.req.param('id'));
    return c.body(null, 204);
  });

  // ── Seguir por donde iba ────────────────────────────────────────────────────

  r.get('/me/playback', (c) => {
    const row = db.prepare('SELECT * FROM playback WHERE user_id = ?').get(c.get('user').id) as
      | { track_ids: string; play_order: string; idx: number; position_ms: number; shuffle: number; repeat: Repeat; device: string | null; updated_at: number }
      | undefined;
    if (!row) return c.json({ playback: null });
    const ids = JSON.parse(row.track_ids) as string[];
    const order = JSON.parse(row.play_order) as number[];
    const found = new Map<string, Track>();
    const rows = db.prepare(`SELECT ${cols} FROM tracks_view v WHERE v.available = 1 AND v.id IN (SELECT value FROM json_each(?))`).all(row.track_ids) as unknown as TrackViewRow[];
    for (const x of rows) found.set(x.id, toTrack(x));

    // Se quitan las que ya no están, renumerando; la que sonaba se conserva, o se pasa a la siguiente que quede.
    const newIndexOf = new Map<number, number>();
    const tracks: Track[] = [];
    ids.forEach((id, i) => {
      const t = found.get(id);
      if (t) {
        newIndexOf.set(i, tracks.length);
        tracks.push(t);
      }
    });
    if (!tracks.length) return c.json({ playback: null });
    const newOrder = order.filter((i) => newIndexOf.has(i)).map((i) => newIndexOf.get(i)!);
    const playing = order[row.idx];
    let index: number;
    let positionMs = row.position_ms;
    if (playing !== undefined && newIndexOf.has(playing)) {
      index = newOrder.indexOf(newIndexOf.get(playing)!);
    } else {
      const after = order.slice(row.idx + 1).find((i) => newIndexOf.has(i));
      index = after !== undefined ? newOrder.indexOf(newIndexOf.get(after)!) : newOrder.length - 1;
      positionMs = 0;
    }
    const playback: Playback = { tracks, order: newOrder, index, positionMs, shuffle: row.shuffle === 1, repeat: row.repeat, device: row.device, updatedAt: row.updated_at };
    return c.json({ playback });
  });

  r.put('/me/playback', async (c) => {
    const b = await readJson(c);
    if (!Array.isArray(b.trackIds) || b.trackIds.length === 0 || b.trackIds.length > MAX_QUEUE) {
      throw new HttpError(400, `La cola tiene que tener entre 1 y ${MAX_QUEUE} canciones.`);
    }
    const ids = b.trackIds.map((x, i) => str(x, `trackIds[${i}]`, { max: 64 }));
    if (!Array.isArray(b.order)) throw new HttpError(400, 'Falta el campo «order».');
    const order = b.order.map((x, i) => int(x, `order[${i}]`, { min: 0, max: ids.length - 1 }));
    if (order.length !== ids.length || new Set(order).size !== order.length) throw new HttpError(400, 'El orden no cuadra con la cola.');
    const index = int(b.index, 'index', { min: 0, max: ids.length - 1 });
    const positionMs = int(b.positionMs, 'positionMs', { min: 0, max: 24 * 3_600_000 });
    if (typeof b.shuffle !== 'boolean') throw new HttpError(400, 'Falta el campo «shuffle».');
    if (!REPEATS.includes(b.repeat as Repeat)) throw new HttpError(400, 'El campo «repeat» no es válido.');
    const device = b.device == null ? null : str(b.device, 'device', { max: 80 });
    db.prepare(
      `INSERT INTO playback (user_id, track_ids, play_order, idx, position_ms, shuffle, repeat, device, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
       ON CONFLICT(user_id) DO UPDATE SET track_ids = excluded.track_ids, play_order = excluded.play_order, idx = excluded.idx,
         position_ms = excluded.position_ms, shuffle = excluded.shuffle, repeat = excluded.repeat, device = excluded.device, updated_at = excluded.updated_at`,
    ).run(c.get('user').id, JSON.stringify(ids), JSON.stringify(order), index, positionMs, b.shuffle ? 1 : 0, b.repeat as Repeat, device, now());
    return c.body(null, 204);
  });

  return r;
}
