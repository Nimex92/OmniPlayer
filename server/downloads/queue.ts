import { mkdir, rm, rmdir, unlink } from 'node:fs/promises';
import { dirname, join, resolve, sep } from 'node:path';
import type { DatabaseSync } from 'node:sqlite';
import type { Config } from '../config.ts';
import { HttpError } from '../http.ts';
import { newId } from '../security.ts';
import { placeUpload } from '../admin/placement.ts';
import { refreshAvailability } from '../scanner/scan.ts';
import { DeezerError, DeezerNotFound, type Deezer, type DzTrack } from '../recs/deezer.ts';
import type { DownloadJob, DownloadStatus } from '../../src/api/types.ts';
import { pickVideo } from './pick.ts';
import { tagFile } from './tag.ts';
import { YtdlpError, type Ytdlp } from './ytdlp.ts';
import { ownedIndex } from './owned.ts';

export interface Downloader {
  /** Pide una canción de Deezer. Si ya se está bajando (o ya está), da ese mismo trabajo. */
  request(deezerTrackId: number, userId: string): Promise<DownloadJob>;
  get(id: string): DownloadJob | null;
  list(): DownloadJob[];
  /** Borra el archivo descargado (solo si lo creó OmniPlayer) o un intento fallido. */
  remove(id: string): Promise<void>;
}

interface Row {
  id: string;
  deezer_track_id: number;
  title: string;
  artist: string;
  album: string | null;
  status: DownloadStatus;
  error: string | null;
  youtube_id: string | null;
  track_id: string | null;
  path: string | null;
  user_name: string | null;
  created_at: number;
  finished_at: number | null;
}

const SELECT = `SELECT d.*, u.name AS user_name FROM downloads d LEFT JOIN users u ON u.id = d.user_id`;
const ACTIVE = ['queued', 'searching', 'downloading', 'tagging'];

export function makeDownloader(o: { db: DatabaseSync; config: Config; deezer: Deezer | null; ytdlp: Ytdlp | null; now?: () => number }): Downloader {
  const { db, config, deezer, ytdlp } = o;
  const now = o.now ?? Date.now;
  const progress = new Map<string, number>();
  const pending = new Map<number, Promise<DownloadJob>>();
  let tail: Promise<void> = Promise.resolve();

  // Lo que estaba a medias cuando se paró el servidor no va a terminar.
  db.prepare(`UPDATE downloads SET status = 'failed', error = 'Se interrumpió al reiniciar el servidor.', finished_at = ? WHERE status IN ('queued', 'searching', 'downloading', 'tagging')`).run(now());

  const toJob = (r: Row): DownloadJob => ({
    id: r.id,
    deezerTrackId: r.deezer_track_id,
    title: r.title,
    artist: r.artist,
    album: r.album,
    status: r.status,
    progress: r.status === 'downloading' ? (progress.get(r.id) ?? 0) : null,
    error: r.error,
    youtubeId: r.youtube_id,
    trackId: r.track_id,
    path: r.path,
    userName: r.user_name,
    createdAt: r.created_at,
    finishedAt: r.finished_at,
  });
  const row = (id: string) => db.prepare(`${SELECT} WHERE d.id = ?`).get(id) as Row | undefined;
  const set = (id: string, fields: Partial<Pick<Row, 'status' | 'error' | 'youtube_id' | 'track_id' | 'path' | 'finished_at'>>) => {
    const keys = Object.keys(fields);
    db.prepare(`UPDATE downloads SET ${keys.map((k) => `${k} = ?`).join(', ')} WHERE id = ?`).run(...keys.map((k) => fields[k as keyof typeof fields] ?? null), id);
  };

  async function work(id: string, t: DzTrack): Promise<void> {
    const yt = ytdlp!;
    const dz = deezer!;
    const dir = join(config.downloadsDir, id);
    try {
      await mkdir(dir, { recursive: true });
      let file: string;
      for (let updated = false; ; ) {
        try {
          set(id, { status: 'searching' });
          const video = pickVideo({ title: t.title, artist: t.artist.name, durationSec: t.duration }, await yt.search(`${t.artist.name} - ${t.title}`));
          set(id, { status: 'downloading', youtube_id: video.id });
          progress.set(id, 0);
          file = await yt.download(video.id, dir, (p) => progress.set(id, p));
          break;
        } catch (e) {
          // YouTube cambia a menudo y rompe yt-dlp: se actualiza y se reintenta una sola vez.
          if (!(e instanceof YtdlpError) || updated) throw e;
          updated = true;
          await yt.update().catch((err: unknown) => console.error('No se ha podido actualizar yt-dlp:', err));
        }
      }
      set(id, { status: 'tagging' });
      const full = await dz.track(t.id).catch(() => t);
      const cover = await dz
        .file(
          async () => {
            const url = full.album.cover_xl ?? full.album.cover_medium;
            if (!url) throw new DeezerNotFound('Sin portada');
            return url;
          },
          'jpg',
          `album-${t.id}`,
        )
        .catch(() => null);
      const year = Number(full.release_date?.slice(0, 4)) || null;
      const meta = { title: full.title, artist: full.artist.name, albumArtist: full.artist.name, album: full.album.title, track: full.track_position ?? null, disc: full.disk_number ?? null, year };
      const tagged = join(dir, 'etiquetada.m4a');
      // Una portada rara no debe impedir guardar la canción.
      await tagFile(file, tagged, meta, cover).catch(() => tagFile(file, tagged, meta, null));
      const name = `${meta.track ? `${String(meta.track).padStart(2, '0')} - ` : ''}${meta.title}.m4a`;
      const placed = await placeUpload(db, config, tagged, name);
      if (placed.status === 'rejected') throw new Error(placed.reason);
      set(id, {
        status: 'done',
        track_id: placed.trackId,
        path: placed.status === 'added' ? placed.path : null,
        finished_at: now(),
      });
    } catch (e) {
      const msg = e instanceof DeezerError ? 'Deezer no responde ahora mismo. Prueba más tarde.' : e instanceof Error ? e.message : String(e);
      console.error(`Descarga ${id} fallida:`, msg);
      set(id, { status: 'failed', error: msg, finished_at: now() });
    } finally {
      progress.delete(id);
      await rm(dir, { recursive: true, force: true });
    }
  }

  async function create(deezerTrackId: number, userId: string): Promise<DownloadJob> {
    const existing = db
      .prepare(
        `${SELECT} LEFT JOIN tracks t ON t.id = d.track_id
         WHERE d.deezer_track_id = ? AND (d.status IN ('queued', 'searching', 'downloading', 'tagging') OR (d.status = 'done' AND t.available = 1))
         ORDER BY d.created_at DESC LIMIT 1`,
      )
      .get(deezerTrackId) as Row | undefined;
    if (existing) return toJob(existing);
    let t: DzTrack;
    try {
      t = await deezer!.track(deezerTrackId);
    } catch (e) {
      if (e instanceof DeezerNotFound) throw new HttpError(404, 'Deezer no tiene esa canción.');
      if (e instanceof DeezerError) throw new HttpError(502, 'Deezer no responde ahora mismo. Prueba más tarde.');
      throw e;
    }
    const id = newId();
    const owned = ownedIndex(db)(deezerTrackId, t.artist.name, t.title);
    db.prepare(
      `INSERT INTO downloads (id, deezer_track_id, title, artist, album, user_id, status, track_id, created_at, finished_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`,
    ).run(id, deezerTrackId, t.title, t.artist.name, t.album.title ?? null, userId, owned ? 'done' : 'queued', owned, now(), owned ? now() : null);
    if (!owned) tail = tail.then(() => work(id, t));
    return toJob(row(id)!);
  }

  return {
    request(deezerTrackId, userId) {
      if (!deezer || !ytdlp) return Promise.reject(new HttpError(503, 'Las descargas están desactivadas.'));
      // Dos clics seguidos: la segunda petición espera a la primera y recibe el mismo trabajo.
      const inFlight = pending.get(deezerTrackId);
      if (inFlight) return inFlight;
      const p = create(deezerTrackId, userId).finally(() => pending.delete(deezerTrackId));
      pending.set(deezerTrackId, p);
      return p;
    },
    get: (id) => {
      const r = row(id);
      return r ? toJob(r) : null;
    },
    list: () => (db.prepare(`${SELECT} ORDER BY d.created_at DESC, d.rowid DESC LIMIT 500`).all() as unknown as Row[]).map(toJob),
    async remove(id) {
      const r = row(id);
      if (!r) throw new HttpError(404, 'No existe esa descarga.');
      if (ACTIVE.includes(r.status)) throw new HttpError(409, 'Espera a que termine la descarga.');
      if (r.status === 'failed') {
        db.prepare('DELETE FROM downloads WHERE id = ?').run(id);
        return;
      }
      if (!r.path) throw new HttpError(409, 'Esta canción no la descargó OmniPlayer: no se borra desde aquí.');
      const root = resolve(config.musicDir);
      const abs = resolve(root, r.path);
      if (!abs.startsWith(root + sep)) throw new HttpError(409, 'Ruta no válida.');
      await unlink(abs).catch((e: NodeJS.ErrnoException) => {
        if (e.code !== 'ENOENT') throw e;
      });
      // Carpetas del álbum y del artista, solo si se han quedado vacías (rmdir falla si no lo están).
      for (let d = dirname(abs); d.startsWith(root + sep); d = dirname(d)) {
        if (!(await rmdir(d).then(() => true, () => false))) break;
      }
      db.prepare('DELETE FROM files WHERE path = ?').run(r.path);
      refreshAvailability(db);
      db.prepare('DELETE FROM downloads WHERE id = ?').run(id);
    },
  };
}
