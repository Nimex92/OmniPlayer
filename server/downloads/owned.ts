import type { DatabaseSync } from 'node:sqlite';
import { libraryIndex } from '../recs/data.ts';
import { nameKey } from '../recs/weights.ts';

/** «Bring Me to Life (Remastered 2017)» y «Bring me to life» son la misma canción. */
const titleKey = (t: string) => nameKey(t.replace(/[([].*?[)\]]/g, ' ').replace(/\s+-\s+.*remaster.*$/i, '')) || nameKey(t);

/**
 * ¿Ya tienes esta canción de Deezer? Por una descarga anterior que sigue en la biblioteca, o por artista y título.
 * Se construye una vez por petición (la biblioteca se lee entera: ≈1000 filas).
 */
export function ownedIndex(db: DatabaseSync): (deezerTrackId: number, artist: string, title: string) => string | null {
  const byName = new Map<string, string>();
  for (const t of libraryIndex(db)) {
    for (const a of new Set([t.nameKey, nameKey(t.track.artist)])) byName.set(`${a}|${titleKey(t.track.title)}`, t.track.id);
  }
  const byDeezer = new Map(
    (
      db
        .prepare(
          `SELECT d.deezer_track_id, d.track_id FROM downloads d JOIN tracks t ON t.id = d.track_id
           WHERE d.status = 'done' AND t.available = 1`,
        )
        .all() as { deezer_track_id: number; track_id: string }[]
    ).map((r) => [r.deezer_track_id, r.track_id]),
  );
  return (id, artist, title) => byDeezer.get(id) ?? byName.get(`${nameKey(artist)}|${titleKey(title)}`) ?? null;
}
