import type { DatabaseSync } from 'node:sqlite';
import { toTrack, TRACK_COLS, type TrackViewRow } from '../library/routes.ts';
import type { Playback, Repeat, Track } from '../../src/api/types.ts';

/** La cola tal como se guarda (ids sin resolver): la de `/me/playback` o la que publica el dispositivo que suena. */
export interface SavedQueue { trackIds: string[]; order: number[]; index: number; positionMs: number; shuffle: boolean; repeat: Repeat; device: string | null; updatedAt: number }

const cols = TRACK_COLS.split(', ').map((c) => `v.${c}`).join(', ');

/** Las canciones disponibles de esa lista, en ese orden (las repetidas, repetidas); las que no existen se quitan. */
export function tracksByIds(db: DatabaseSync, ids: string[]): Track[] {
  if (!ids.length) return [];
  const rows = db.prepare(`SELECT ${cols} FROM tracks_view v WHERE v.available = 1 AND v.id IN (SELECT value FROM json_each(?))`).all(JSON.stringify(ids)) as unknown as TrackViewRow[];
  const found = new Map(rows.map((x) => [x.id, toTrack(x)]));
  return ids.flatMap((id) => found.get(id) ?? []);
}

/** Resuelve la cola: quita las que ya no están, renumerando; la que sonaba se conserva, o se pasa a la siguiente que quede. */
export function playbackFrom(db: DatabaseSync, q: SavedQueue): Playback | null {
  const found = new Map(tracksByIds(db, q.trackIds).map((t) => [t.id, t]));
  const newIndexOf = new Map<number, number>();
  const tracks: Track[] = [];
  q.trackIds.forEach((id, i) => {
    const t = found.get(id);
    if (t) {
      newIndexOf.set(i, tracks.length);
      tracks.push(t);
    }
  });
  if (!tracks.length) return null;
  const newOrder = q.order.filter((i) => newIndexOf.has(i)).map((i) => newIndexOf.get(i)!);
  const playing = q.order[q.index];
  let index: number;
  let positionMs = q.positionMs;
  if (playing !== undefined && newIndexOf.has(playing)) {
    index = newOrder.indexOf(newIndexOf.get(playing)!);
  } else {
    const after = q.order.slice(q.index + 1).find((i) => newIndexOf.has(i));
    index = after !== undefined ? newOrder.indexOf(newIndexOf.get(after)!) : newOrder.length - 1;
    positionMs = 0;
  }
  return { tracks, order: newOrder, index, positionMs, shuffle: q.shuffle, repeat: q.repeat, device: q.device, updatedAt: q.updatedAt };
}

/** Lo que devuelve `GET /me/playback`. */
export function loadPlayback(db: DatabaseSync, userId: string): Playback | null {
  const row = db.prepare('SELECT * FROM playback WHERE user_id = ?').get(userId) as
    | { track_ids: string; play_order: string; idx: number; position_ms: number; shuffle: number; repeat: Repeat; device: string | null; updated_at: number }
    | undefined;
  if (!row) return null;
  return playbackFrom(db, {
    trackIds: JSON.parse(row.track_ids) as string[],
    order: JSON.parse(row.play_order) as number[],
    index: row.idx,
    positionMs: row.position_ms,
    shuffle: row.shuffle === 1,
    repeat: row.repeat,
    device: row.device,
    updatedAt: row.updated_at,
  });
}
