import type { DatabaseSync } from 'node:sqlite';
import { HttpError } from '../http.ts';
import { toTrack, TRACK_COLS, type TrackViewRow } from '../library/routes.ts';
import type { Playlist, PlaylistDetail } from '../../src/api/types.ts';

export interface PlaylistRow {
  id: string;
  user_id: string;
  owner_name: string;
  name: string;
  is_public: number;
  created_at: number;
  updated_at: number;
}

const COLS = 'p.id, p.user_id, u.name AS owner_name, p.name, p.is_public, p.created_at, p.updated_at';
const FROM = 'playlists p JOIN users u ON u.id = p.user_id';
const NOT_FOUND = 'No existe esa lista.';
const trackCols = TRACK_COLS.split(', ').map((c) => `v.${c}`).join(', ');

/** Listas con su dueño: propias, públicas de otros y guardadas. Lo que no se puede leer responde 404. */
export function playlistStore(db: DatabaseSync) {
  const one = (sql: string, ...args: string[]) => db.prepare(sql).get(...args) as PlaylistRow | undefined;
  const many = (sql: string, ...args: string[]) => db.prepare(sql).all(...args) as unknown as PlaylistRow[];

  function summary(p: PlaylistRow, viewerId: string): Playlist {
    const totals = db
      .prepare(
        `SELECT COUNT(*) AS n, COALESCE(SUM(v.duration_ms), 0) AS dur FROM playlist_entries e JOIN tracks_view v ON v.id = e.track_id
         WHERE e.playlist_id = ? AND v.available = 1`,
      )
      .get(p.id) as { n: number; dur: number };
    // Mosaico: las cuatro primeras carátulas distintas.
    const covers = db
      .prepare(
        `SELECT e.track_id AS id FROM playlist_entries e JOIN tracks_view v ON v.id = e.track_id
         WHERE e.playlist_id = ? AND v.available = 1 AND v.has_cover = 1 GROUP BY e.track_id ORDER BY MIN(e.position) LIMIT 4`,
      )
      .all(p.id) as { id: string }[];
    const saved = !!db.prepare('SELECT 1 FROM saved_playlists WHERE user_id = ? AND playlist_id = ?').get(viewerId, p.id);
    return {
      id: p.id,
      name: p.name,
      trackCount: totals.n,
      durationMs: totals.dur,
      coverTrackIds: covers.map((x) => x.id),
      createdAt: p.created_at,
      updatedAt: p.updated_at,
      owner: { id: p.user_id, name: p.owner_name },
      isPublic: p.is_public === 1,
      saved,
    };
  }

  function detail(p: PlaylistRow, viewerId: string): PlaylistDetail {
    const rows = db
      .prepare(
        `SELECT e.id AS entry_id, e.added_at AS entry_added_at, ${trackCols} FROM playlist_entries e JOIN tracks_view v ON v.id = e.track_id
         WHERE e.playlist_id = ? AND v.available = 1 ORDER BY e.position, e.id`,
      )
      .all(p.id) as unknown as (TrackViewRow & { entry_id: number; entry_added_at: number })[];
    return { ...summary(p, viewerId), entries: rows.map((x) => ({ id: x.entry_id, addedAt: x.entry_added_at, track: toTrack(x) })) };
  }

  /** Solo si es del usuario; la de otra persona (pública o no) es 404. */
  function own(viewerId: string, id: string): PlaylistRow {
    const p = one(`SELECT ${COLS} FROM ${FROM} WHERE p.id = ? AND p.user_id = ?`, id, viewerId);
    if (!p) throw new HttpError(404, NOT_FOUND);
    return p;
  }

  /** Suya, o pública con dueño activo. */
  function readable(viewerId: string, id: string): PlaylistRow {
    const p = one(`SELECT ${COLS} FROM ${FROM} WHERE p.id = ? AND (p.user_id = ? OR (p.is_public = 1 AND u.disabled = 0))`, id, viewerId);
    if (!p) throw new HttpError(404, NOT_FOUND);
    return p;
  }

  const publicOf = (ownerId: string) =>
    many(`SELECT ${COLS} FROM ${FROM} WHERE p.user_id = ? AND p.is_public = 1 AND u.disabled = 0 ORDER BY p.updated_at DESC, p.rowid DESC`, ownerId);

  const savedBy = (userId: string) =>
    many(
      `SELECT ${COLS} FROM saved_playlists s JOIN playlists p ON p.id = s.playlist_id JOIN users u ON u.id = p.user_id
       WHERE s.user_id = ? AND p.is_public = 1 AND u.disabled = 0 ORDER BY s.saved_at DESC, s.rowid DESC`,
      userId,
    );

  const allPublic = () => many(`SELECT ${COLS} FROM ${FROM} WHERE p.is_public = 1 AND u.disabled = 0 ORDER BY p.updated_at DESC, p.rowid DESC`);

  const ownList = (userId: string) => many(`SELECT ${COLS} FROM ${FROM} WHERE p.user_id = ? ORDER BY p.updated_at DESC, p.rowid DESC`, userId);

  return { summary, detail, own, readable, publicOf, savedBy, allPublic, ownList };
}
