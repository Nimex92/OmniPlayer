import { availableParallelism } from 'node:os';
import { readdir, stat } from 'node:fs/promises';
import { existsSync } from 'node:fs';
import { dirname, extname, join, relative, sep } from 'node:path';
import type { DatabaseSync } from 'node:sqlite';
import type { Config } from '../config.ts';
import { audioHash, makeThumbnail } from '../ffmpeg.ts';
import { readTrackFile, type ScannedFile } from './tags.ts';

export const AUDIO_EXTENSIONS = new Set(['.flac', '.mp3', '.m4a', '.ogg', '.opus', '.wav']);
export const COVER_SIZES = [200, 600] as const;

export interface ScanResult {
  added: number;
  updated: number;
  removed: number;
  problems: number;
  durationMs: number;
}

const running = new WeakMap<DatabaseSync, Promise<ScanResult>>();

/** Repasa MUSIC_DIR. Una sola pasada a la vez por base de datos: si ya hay una, devuelve la misma promesa. */
export function scanLibrary(db: DatabaseSync, config: Config): Promise<ScanResult> {
  const current = running.get(db);
  if (current) return current;
  const p = doScan(db, config).finally(() => running.delete(db));
  running.set(db, p);
  return p;
}

export const isScanning = (db: DatabaseSync) => running.has(db);

async function* walk(root: string, dir = root): AsyncGenerator<string> {
  let entries;
  try {
    entries = await readdir(dir, { withFileTypes: true });
  } catch {
    return;
  }
  for (const e of entries) {
    if (e.name.startsWith('.')) continue;
    const abs = join(dir, e.name);
    if (e.isDirectory()) yield* walk(root, abs);
    else if (e.isFile() && AUDIO_EXTENSIONS.has(extname(e.name).toLowerCase())) yield abs;
  }
}

/** Busca cover/folder.(jpg|jpeg|png) en la carpeta del archivo. */
async function folderCover(absFile: string): Promise<string | null> {
  const dir = dirname(absFile);
  let names: string[];
  try {
    names = await readdir(dir);
  } catch {
    return null;
  }
  const found = names.find((n) => /^(cover|folder)\.(jpe?g|png)$/i.test(n));
  return found ? join(dir, found) : null;
}

/** Procesa un archivo (nuevo o cambiado) y lo deja en `tracks`, `files` y el índice. Devuelve si la pista es nueva. */
/** knownHash: el hash del audio si ya se ha calculado (las subidas), para no repetirlo. */
export async function indexFile(db: DatabaseSync, config: Config, abs: string, now = Date.now(), knownHash?: string): Promise<{ trackId: string | null; isNew: boolean; problem: string | null }> {
  const rel = relative(config.musicDir, abs).split(sep).join('/');
  const st = await stat(abs);
  const info = await readTrackFile(abs, rel);
  let id: string | null = null;
  if (info.problem !== 'no se puede leer') {
    try {
      id = knownHash ?? (await audioHash(abs));
    } catch {
      info.problem = 'no se puede leer';
    }
  }
  if (!id) {
    db.prepare(
      `INSERT INTO files (path, track_id, size, mtime_ms, scanned_at, problem) VALUES (?, NULL, ?, ?, ?, ?)
       ON CONFLICT(path) DO UPDATE SET track_id = NULL, size = excluded.size, mtime_ms = excluded.mtime_ms, scanned_at = excluded.scanned_at, problem = excluded.problem`,
    ).run(rel, st.size, Math.trunc(st.mtimeMs), now, info.problem);
    return { trackId: null, isNew: false, problem: info.problem };
  }
  const hasCover = await writeCovers(config, id, info, abs);
  const isNew = !db.prepare('SELECT 1 FROM tracks WHERE id = ?').get(id);
  db.prepare(
    `INSERT INTO tracks (id, available, title, artist, album_artist, album, track_no, disc_no, year, genre, duration_ms, codec, bitrate, sample_rate, has_cover, problem, added_at, updated_at)
     VALUES (?, 1, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
     ON CONFLICT(id) DO UPDATE SET available = 1, title = excluded.title, artist = excluded.artist, album_artist = excluded.album_artist,
       album = excluded.album, track_no = excluded.track_no, disc_no = excluded.disc_no, year = excluded.year, genre = excluded.genre,
       duration_ms = excluded.duration_ms, codec = excluded.codec, bitrate = excluded.bitrate, sample_rate = excluded.sample_rate,
       has_cover = excluded.has_cover, problem = excluded.problem, updated_at = excluded.updated_at`,
  ).run(
    id, info.title, info.artist, info.albumArtist, info.album, info.trackNo, info.discNo, info.year, info.genre,
    info.durationMs, info.codec, info.bitrate, info.sampleRate, hasCover ? 1 : 0, info.problem, now, now,
  );
  db.prepare(
    `INSERT INTO files (path, track_id, size, mtime_ms, scanned_at, problem) VALUES (?, ?, ?, ?, ?, ?)
     ON CONFLICT(path) DO UPDATE SET track_id = excluded.track_id, size = excluded.size, mtime_ms = excluded.mtime_ms, scanned_at = excluded.scanned_at, problem = excluded.problem`,
  ).run(rel, id, st.size, Math.trunc(st.mtimeMs), now, info.problem);
  reindex(db, id);
  return { trackId: id, isNew, problem: info.problem };
}

async function writeCovers(config: Config, id: string, info: ScannedFile, abs: string): Promise<boolean> {
  const done = COVER_SIZES.every((s) => existsSync(join(config.coverDir, `${id}-${s}.jpg`)));
  if (done) return true;
  const src = info.cover ?? (await folderCover(abs));
  if (!src) return false;
  try {
    for (const s of COVER_SIZES) await makeThumbnail(src, join(config.coverDir, `${id}-${s}.jpg`), s);
    return true;
  } catch {
    return false;
  }
}

/** Actualiza el índice de búsqueda de una pista con lo que se muestra (incluidas correcciones). */
export function reindex(db: DatabaseSync, id: string): void {
  const row = db.prepare('SELECT rowid, title, artist, album FROM tracks_view WHERE id = ?').get(id) as
    | { rowid: number; title: string | null; artist: string | null; album: string | null }
    | undefined;
  if (!row) return;
  db.prepare('DELETE FROM tracks_fts WHERE rowid = ?').run(row.rowid);
  db.prepare('INSERT INTO tracks_fts (rowid, title, artist, album) VALUES (?, ?, ?, ?)').run(row.rowid, row.title ?? '', row.artist ?? '', row.album ?? '');
}

/** Marca disponibles las pistas con algún archivo, y no disponibles las demás (nunca se borran). */
export function refreshAvailability(db: DatabaseSync): void {
  db.exec(`UPDATE tracks SET available = CASE WHEN EXISTS (SELECT 1 FROM files f WHERE f.track_id = tracks.id) THEN 1 ELSE 0 END`);
}

async function doScan(db: DatabaseSync, config: Config): Promise<ScanResult> {
  const started = Date.now();
  const known = new Map(
    (db.prepare('SELECT path, size, mtime_ms FROM files').all() as { path: string; size: number; mtime_ms: number }[]).map((r) => [r.path, r]),
  );
  const seen = new Set<string>();
  const todo: string[] = [];
  for await (const abs of walk(config.musicDir)) {
    const rel = relative(config.musicDir, abs).split(sep).join('/');
    seen.add(rel);
    const k = known.get(rel);
    if (k) {
      const st = await stat(abs);
      if (k.size === st.size && k.mtime_ms === Math.trunc(st.mtimeMs)) continue;
    }
    todo.push(abs);
  }

  const result: ScanResult = { added: 0, updated: 0, removed: 0, problems: 0, durationMs: 0 };
  let next = 0;
  const worker = async () => {
    while (next < todo.length) {
      const abs = todo[next++]!;
      try {
        const r = await indexFile(db, config, abs);
        if (r.isNew) result.added++;
        else if (r.trackId) result.updated++;
      } catch (e) {
        console.error(`No se ha podido procesar ${abs}:`, e);
      }
    }
  };
  await Promise.all(Array.from({ length: Math.min(availableParallelism(), Math.max(todo.length, 1)) }, worker));

  const del = db.prepare('DELETE FROM files WHERE path = ?');
  for (const path of known.keys()) {
    if (!seen.has(path)) {
      del.run(path);
      result.removed++;
    }
  }
  refreshAvailability(db);
  result.problems = (db.prepare('SELECT COUNT(*) AS n FROM files WHERE problem IS NOT NULL').get() as { n: number }).n;
  result.durationMs = Date.now() - started;
  db.prepare("INSERT INTO meta (key, value) VALUES ('last_scan', ?) ON CONFLICT(key) DO UPDATE SET value = excluded.value").run(
    JSON.stringify({ ...result, at: Date.now() }),
  );
  return result;
}
