import type { DatabaseSync } from 'node:sqlite';
import { TRACK_COLS, toTrack, type TrackViewRow } from '../library/routes.ts';
import type { Track } from '../../src/api/types.ts';
import { genreFamilies, nameKey, playWeight } from './weights.ts';

/** Una escucha cuenta si se oyó entera o al menos 30 s. */
export const COUNTED = '(p.ms_played >= 30000 OR p.completed = 1)';

export interface LibTrack {
  track: Track;
  /** Clave interna del artista (la de tracks_view) y la de comparar nombres. */
  artistKey: string;
  artistName: string;
  nameKey: string;
  albumKey: string;
  families: string[];
  year: number | null;
  addedAt: number;
}

/** Toda la biblioteca disponible, con lo que hace falta para recomendar (≈1000 filas: se lee entera). */
export function libraryIndex(db: DatabaseSync): LibTrack[] {
  const rows = db
    .prepare(`SELECT ${TRACK_COLS}, genre, year, added_at FROM tracks_view WHERE available = 1`)
    .all() as unknown as (TrackViewRow & { genre: string | null; year: number | null; added_at: number })[];
  return rows.map((r) => {
    const artistName = r.album_artist ?? r.artist ?? '';
    return {
      track: toTrack(r),
      artistKey: r.artist_key,
      artistName,
      nameKey: nameKey(artistName),
      albumKey: r.album_key,
      families: genreFamilies(r.genre),
      year: r.year,
      addedAt: r.added_at,
    };
  });
}

export interface Listening {
  /** Peso de cada canción (escuchas que cuentan, lo reciente vale más). */
  weights: Map<string, number>;
  /** Escuchas que cuentan, sin peso, y la última de cada canción. */
  counts: Map<string, number>;
  lastPlayed: Map<string, number>;
}

export function listening(db: DatabaseSync, userId: string, now: number, since = 0): Listening {
  const rows = db
    .prepare(`SELECT p.track_id, p.started_at FROM plays p WHERE p.user_id = ? AND ${COUNTED} AND p.started_at >= ?`)
    .all(userId, since) as { track_id: string; started_at: number }[];
  const weights = new Map<string, number>();
  const counts = new Map<string, number>();
  const lastPlayed = new Map<string, number>();
  for (const r of rows) {
    weights.set(r.track_id, (weights.get(r.track_id) ?? 0) + playWeight(now - r.started_at));
    counts.set(r.track_id, (counts.get(r.track_id) ?? 0) + 1);
    lastPlayed.set(r.track_id, Math.max(lastPlayed.get(r.track_id) ?? 0, r.started_at));
  }
  return { weights, counts, lastPlayed };
}

/** Me gusta del usuario, lo último primero. */
export const likedIds = (db: DatabaseSync, userId: string): string[] =>
  (db.prepare('SELECT track_id FROM likes WHERE user_id = ? ORDER BY liked_at DESC, rowid DESC').all(userId) as { track_id: string }[]).map((r) => r.track_id);
