import { chmod, copyFile, mkdir, rename, rm, rmdir, stat, unlink } from 'node:fs/promises';
import { dirname, join, resolve, sep } from 'node:path';
import type { DatabaseSync } from 'node:sqlite';
import type { Config } from '../config.ts';
import { HttpError } from '../http.ts';
import { newId } from '../security.ts';
import { placeUpload } from '../admin/placement.ts';
import { indexFile, refreshAvailability } from '../scanner/scan.ts';
import { DeezerError, DeezerNotFound, type Deezer, type DzTrack } from '../recs/deezer.ts';
import type { DownloadJob, DownloadStatus, VideoStatus } from '../../src/api/types.ts';
import { audioHash, run } from '../ffmpeg.ts';
import { pickClips, pickVideo } from './pick.ts';
import { envelope, matchClip } from './sync.ts';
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
  /**
   * Una fallida se descarga con ese vídeo de YouTube en vez de buscarlo. A una hecha se le cambia el audio por el de ese
   * vídeo (cuando la que eligió no era la buena): mismo archivo y etiquetas; escuchas, me gusta, listas y colas pasan a
   * la canción nueva; el videoclip se busca de nuevo.
   */
  replace(id: string, youtubeId: string): DownloadJob;
  /** Pone como videoclip un vídeo concreto (si suena como la canción; si no, se queda el de antes). */
  setClip(id: string, youtubeId: string): DownloadJob;
  /** Quita el videoclip: la canción vuelve a enseñar su portada. */
  removeClip(id: string): Promise<void>;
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
  video_status: VideoStatus | null;
  user_name: string | null;
  created_at: number;
  finished_at: number | null;
}

const SELECT = `SELECT d.*, u.name AS user_name FROM downloads d LEFT JOIN users u ON u.id = d.user_id`;
const ACTIVE = ['queued', 'searching', 'downloading', 'tagging'];
/**
 * Parte de los tramos de 10 s que deben encajar para aceptar el clip (ver sync.ts). Con clips reales: los buenos dan
 * 0,69–1,00; el clip original de una canción versionada (otra grabación con la misma estructura) dio 0,50.
 */
export const CLIP_MIN_SCORE = 0.6;

export function makeDownloader(o: { db: DatabaseSync; config: Config; deezer: Deezer | null; ytdlp: Ytdlp | null; now?: () => number }): Downloader {
  const { db, config, deezer, ytdlp } = o;
  const now = o.now ?? Date.now;
  const progress = new Map<string, number>();
  const pending = new Map<number, Promise<DownloadJob>>();

  // Una cosa cada vez; las canciones pasan por delante de los videoclips pendientes.
  const songs: (() => Promise<void>)[] = [];
  const clips: (() => Promise<void>)[] = [];
  let busy = false;
  const pump = async () => {
    if (busy) return;
    busy = true;
    try {
      for (let job = songs.shift() ?? clips.shift(); job; job = songs.shift() ?? clips.shift()) await job().catch((e: unknown) => console.error('Descargas:', e));
    } finally {
      busy = false;
    }
  };
  const enqueue = (list: (() => Promise<void>)[], job: () => Promise<void>) => {
    list.push(job);
    void pump();
  };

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
    videoStatus: r.video_status,
    userName: r.user_name,
    createdAt: r.created_at,
    finishedAt: r.finished_at,
  });
  const row = (id: string) => db.prepare(`${SELECT} WHERE d.id = ?`).get(id) as Row | undefined;
  const set = (id: string, fields: Partial<Pick<Row, 'status' | 'error' | 'youtube_id' | 'track_id' | 'path' | 'finished_at' | 'video_status'>>) => {
    const keys = Object.keys(fields);
    db.prepare(`UPDATE downloads SET ${keys.map((k) => `${k} = ?`).join(', ')} WHERE id = ?`).run(...keys.map((k) => fields[k as keyof typeof fields] ?? null), id);
  };

  /** YouTube cambia a menudo y rompe yt-dlp: si falla por eso, se actualiza y se reintenta una sola vez. */
  async function withUpdate<T>(fn: () => Promise<T>): Promise<T> {
    try {
      return await fn();
    } catch (e) {
      if (!(e instanceof YtdlpError)) throw e;
      await ytdlp!.update().catch((err: unknown) => console.error('No se ha podido actualizar yt-dlp:', err));
      return fn();
    }
  }

  /** Etiqueta el audio bajado con lo de Deezer (título, artista, álbum, pista, año y carátula). */
  async function tagFromDeezer(dir: string, file: string, t: DzTrack) {
    const dz = deezer!;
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
    return { tagged, meta };
  }

  /** Baja y etiqueta una canción. Con `videoId` (un enlace pegado a mano) no se busca en YouTube: se usa ese vídeo. */
  async function work(id: string, t: DzTrack, videoId?: string): Promise<void> {
    const yt = ytdlp!;
    const dir = join(config.downloadsDir, id);
    try {
      await mkdir(dir, { recursive: true });
      let file: string;
      for (let updated = false; ; ) {
        try {
          set(id, { status: videoId ? 'downloading' : 'searching' });
          const video = videoId ? { id: videoId } : pickVideo({ title: t.title, artist: t.artist.name, durationSec: t.duration }, await yt.search(`${t.artist.name} - ${t.title}`));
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
      const { tagged, meta } = await tagFromDeezer(dir, file, t);
      const name = `${meta.track ? `${String(meta.track).padStart(2, '0')} - ` : ''}${meta.title}.m4a`;
      const placed = await placeUpload(db, config, tagged, name);
      if (placed.status === 'rejected') throw new Error(placed.reason);
      const added = placed.status === 'added';
      set(id, {
        status: 'done',
        track_id: placed.trackId,
        path: added ? placed.path : null,
        finished_at: now(),
        video_status: added && placed.trackId ? 'pending' : null,
      });
      // Con un enlace pegado a mano, ese vídeo es el primer candidato a videoclip.
      if (added && placed.trackId) enqueue(clips, () => clipWork(id, videoId));
    } catch (e) {
      const msg = e instanceof DeezerError ? 'Deezer no responde ahora mismo. Prueba más tarde.' : e instanceof Error ? e.message : String(e);
      console.error(`Descarga ${id} fallida:`, msg);
      set(id, { status: 'failed', error: msg, finished_at: now() });
    } finally {
      progress.delete(id);
      await rm(dir, { recursive: true, force: true });
    }
  }

  /**
   * El videoclip de una canción descargada: búsqueda aparte, se comprueba por el sonido que es la misma grabación (y se
   * calcula el desfase) y se baja el vídeo sin sonido a DATA_DIR/videos. Si nada encaja, la canción se queda sin clip.
   */
  async function clipWork(id: string, first?: string, only = false): Promise<void> {
    const r = row(id);
    // Borrada mientras esperaba, o ya hecho por otro trabajo (p. ej. tras cambiarla por otro vídeo).
    if (!r || r.status !== 'done' || r.video_status !== 'pending' || !r.track_id || !r.path || !deezer || !ytdlp) return;
    const trackId = r.track_id;
    const dir = join(config.downloadsDir, `clip-${id}`);
    // Elegido a mano y no vale: se queda como estaba (con su clip de antes, si tenía) y se dice por qué.
    const keep = (error: string) => set(id, { video_status: db.prepare('SELECT 1 FROM videos WHERE track_id = ?').get(trackId) ? 'done' : 'none', error });
    set(id, { video_status: 'searching' });
    try {
      await mkdir(dir, { recursive: true });
      const t = only ? { title: r.title } : await deezer.track(r.deezer_track_id);
      // Si se eligió el vídeo a mano, se prueba antes que nada: suele ser el que tiene la imagen buena.
      let found: { id: string }[] = [];
      if (!only) {
        const dz = t as DzTrack;
        found = pickClips({ title: dz.title, artist: dz.artist.name, durationSec: dz.duration }, await ytdlp.search(`${dz.artist.name} - ${dz.title} official video`));
      }
      const candidates = [...(first ? [{ id: first }] : []), ...found.filter((c) => c.id !== first)];
      const songEnv = candidates.length ? await envelope(resolve(config.musicDir, r.path)) : null;
      for (const c of candidates) {
        const audio = await ytdlp.download(c.id, dir, undefined, { format: 'clip-audio', name: 'clip' });
        const match = matchClip(songEnv!, await envelope(audio));
        await unlink(audio).catch(() => {});
        console.log(`Videoclip de «${t.title}»: ${c.id} encaja ${match.score.toFixed(2)} (desfases ${match.sync.map((p) => `${p.atMs / 1000}s→${p.offsetMs}ms`).join(', ')})`);
        if (match.score < CLIP_MIN_SCORE || !match.sync.length) continue;
        const video = await ytdlp.download(c.id, dir, undefined, { format: 'video', name: 'video' });
        const [width, height] = (await run('ffprobe', ['-v', 'error', '-select_streams', 'v:0', '-show_entries', 'stream=width,height', '-of', 'csv=p=0', video]))
          .toString()
          .trim()
          .split(',')
          .map(Number);
        const rel = `videos/${trackId}.mp4`;
        const dest = resolve(config.dataDir, rel);
        await mkdir(config.videosDir, { recursive: true });
        await rename(video, dest).catch(async () => {
          await copyFile(video, dest);
          await unlink(video);
        });
        if (!row(id)) {
          await unlink(dest).catch(() => {}); // la borraron mientras tanto
          return;
        }
        db.prepare(
          `INSERT INTO videos (track_id, youtube_id, path, offset_ms, sync, width, height, bytes, created_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
           ON CONFLICT(track_id) DO UPDATE SET youtube_id = excluded.youtube_id, path = excluded.path, offset_ms = excluded.offset_ms, sync = excluded.sync,
             width = excluded.width, height = excluded.height, bytes = excluded.bytes, created_at = excluded.created_at`,
        ).run(trackId, c.id, rel, match.sync[0]!.offsetMs, JSON.stringify(match.sync), width || null, height || null, (await stat(dest)).size, now());
        set(id, only ? { video_status: 'done', error: null } : { video_status: 'done' });
        return;
      }
      if (only) keep('El videoclip que pegaste no suena como la canción: no se ha puesto.');
      else set(id, { video_status: 'none' });
    } catch (e) {
      const msg = e instanceof Error ? e.message : String(e);
      console.error(`Videoclip de la descarga ${id}:`, msg);
      if (row(id)) {
        if (only) keep(`No se ha podido poner el videoclip: ${msg}`);
        else set(id, { video_status: 'failed' });
      }
    } finally {
      await rm(dir, { recursive: true, force: true });
    }
  }

  // Clips que faltan de lo ya descargado (de antes de la fase 4.5 o que se cortaron al reiniciar).
  if (deezer && ytdlp) {
    const missing = db
      .prepare(
        `SELECT id FROM downloads WHERE status = 'done' AND path IS NOT NULL AND track_id IS NOT NULL
         AND (video_status IS NULL OR video_status IN ('pending', 'searching')) ORDER BY created_at`,
      )
      .all() as { id: string }[];
    for (const m of missing) {
      db.prepare("UPDATE downloads SET video_status = 'pending' WHERE id = ?").run(m.id);
      enqueue(clips, () => clipWork(m.id));
    }
  }

  /** Borra el videoclip de una canción (archivo, siempre dentro de DATA_DIR/videos, y fila). */
  async function dropClip(trackId: string) {
    const video = db.prepare('SELECT path FROM videos WHERE track_id = ?').get(trackId) as { path: string } | undefined;
    if (!video) return;
    const vabs = resolve(config.dataDir, video.path);
    if (vabs.startsWith(resolve(config.videosDir) + sep)) await unlink(vabs).catch(() => {});
    db.prepare('DELETE FROM videos WHERE track_id = ?').run(trackId);
  }

  /** Lleva todo lo que apuntaba a una canción (escuchas, me gusta, listas, colas, correcciones) a otra. */
  function moveTrack(from: string, to: string) {
    db.exec('BEGIN');
    try {
      db.prepare('UPDATE plays SET track_id = ? WHERE track_id = ?').run(to, from);
      db.prepare('UPDATE OR IGNORE likes SET track_id = ? WHERE track_id = ?').run(to, from);
      db.prepare('DELETE FROM likes WHERE track_id = ?').run(from);
      db.prepare('UPDATE playlist_entries SET track_id = ? WHERE track_id = ?').run(to, from);
      db.prepare('UPDATE playback SET track_ids = replace(track_ids, ?, ?) WHERE instr(track_ids, ?) > 0').run(JSON.stringify(from), JSON.stringify(to), JSON.stringify(from));
      db.prepare('UPDATE OR IGNORE track_overrides SET track_id = ? WHERE track_id = ?').run(to, from);
      db.prepare('DELETE FROM track_overrides WHERE track_id = ?').run(from);
      db.prepare('UPDATE downloads SET track_id = ? WHERE track_id = ?').run(to, from);
      db.exec('COMMIT');
    } catch (e) {
      db.exec('ROLLBACK');
      throw e;
    }
  }

  async function replaceWork(id: string, videoId: string, previous: string | null): Promise<void> {
    const dir = join(config.downloadsDir, `cambio-${id}`);
    try {
      const r = row(id);
      if (!r?.path || !r.track_id) throw new Error('La descarga ya no está.');
      const root = resolve(config.musicDir);
      const abs = resolve(root, r.path);
      if (!abs.startsWith(root + sep)) throw new Error('Ruta no válida.');
      await mkdir(dir, { recursive: true });
      const t = await deezer!.track(r.deezer_track_id);
      progress.set(id, 0);
      const file = await withUpdate(() => ytdlp!.download(videoId, dir, (p) => progress.set(id, p)));
      set(id, { status: 'tagging' });
      const { tagged } = await tagFromDeezer(dir, file, t);
      const fresh = await audioHash(tagged);
      if (fresh === r.track_id) throw new Error('ese vídeo tiene el mismo audio que ya había.');
      // Se cambia de golpe en el mismo sitio: quien lo esté escuchando o Jellyfin nunca ven un archivo a medias.
      const part = `${abs}.cambio`;
      await copyFile(tagged, part);
      await chmod(part, 0o664);
      await rename(part, abs);
      await indexFile(db, config, abs, now(), fresh);
      const old = r.track_id;
      moveTrack(old, fresh);
      await dropClip(old);
      refreshAvailability(db);
      set(id, { status: 'done', error: null, youtube_id: videoId, finished_at: now(), video_status: 'pending' });
      console.log(`Descarga ${id}: cambiada por ${videoId}`);
      enqueue(clips, () => clipWork(id, videoId));
    } catch (e) {
      const msg = e instanceof DeezerError ? 'Deezer no responde ahora mismo.' : e instanceof Error ? e.message : String(e);
      console.error(`Cambio de la descarga ${id} fallido:`, msg);
      set(id, { status: 'done', error: `No se ha podido cambiar: ${msg}`, youtube_id: previous });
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
    if (!owned) enqueue(songs, () => work(id, t));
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
    replace(id, youtubeId) {
      if (!deezer || !ytdlp) throw new HttpError(503, 'Las descargas están desactivadas.');
      const r = row(id);
      if (!r) throw new HttpError(404, 'No existe esa descarga.');
      if (ACTIVE.includes(r.status)) throw new HttpError(409, 'Espera a que termine la descarga.');
      if (r.status === 'failed') {
        // No se encontró sola en YouTube: se descarga con el enlace que has pegado.
        const other = db
          .prepare(`SELECT 1 FROM downloads WHERE deezer_track_id = ? AND id <> ? AND status <> 'failed'`)
          .get(r.deezer_track_id, id);
        if (other) throw new HttpError(409, 'Esta canción ya se está descargando o ya está en la biblioteca.');
        // Los otros intentos fallidos de la misma canción ya no dicen nada nuevo.
        db.prepare(`DELETE FROM downloads WHERE deezer_track_id = ? AND id <> ? AND status = 'failed'`).run(r.deezer_track_id, id);
        set(id, { status: 'queued', error: null, youtube_id: youtubeId, finished_at: null });
        enqueue(songs, async () => {
          let t: DzTrack;
          try {
            t = await deezer.track(r.deezer_track_id);
          } catch {
            set(id, { status: 'failed', error: 'Deezer no responde ahora mismo. Prueba más tarde.', finished_at: now() });
            return;
          }
          await work(id, t, youtubeId);
        });
        return toJob(row(id)!);
      }
      if (r.status !== 'done' || !r.path || !r.track_id) throw new HttpError(409, 'Solo se pueden cambiar las canciones que descargó OmniPlayer.');
      if (r.youtube_id === youtubeId) throw new HttpError(400, 'Ya suena ese vídeo.');
      set(id, { status: 'downloading', error: null, youtube_id: youtubeId });
      enqueue(songs, () => replaceWork(id, youtubeId, r.youtube_id));
      return toJob(row(id)!);
    },
    setClip(id, youtubeId) {
      if (!deezer || !ytdlp) throw new HttpError(503, 'Las descargas están desactivadas.');
      const r = row(id);
      if (!r) throw new HttpError(404, 'No existe esa descarga.');
      if (r.status !== 'done' || !r.path || !r.track_id) throw new HttpError(409, 'Solo se puede poner videoclip a las canciones que descargó OmniPlayer.');
      if (r.video_status === 'pending' || r.video_status === 'searching') throw new HttpError(409, 'Espera a que termine de buscar el videoclip.');
      set(id, { video_status: 'pending', error: null });
      enqueue(songs, () => clipWork(id, youtubeId, true)); // lo pidió alguien: no espera a los clips automáticos
      return toJob(row(id)!);
    },
    async removeClip(id) {
      const r = row(id);
      if (!r) throw new HttpError(404, 'No existe esa descarga.');
      if (r.video_status === 'pending' || r.video_status === 'searching') throw new HttpError(409, 'Espera a que termine de buscar el videoclip.');
      if (r.track_id) await dropClip(r.track_id);
      set(id, { video_status: 'none' });
    },
    list: () => (db.prepare(`${SELECT} ORDER BY d.created_at DESC, d.rowid DESC LIMIT 500`).all() as unknown as Row[]).map(toJob),
    async remove(id) {
      const r = row(id);
      if (!r) throw new HttpError(404, 'No existe esa descarga.');
      if (ACTIVE.includes(r.status)) throw new HttpError(409, 'Espera a que termine la descarga.');
      // Si se está buscando su videoclip, esa búsqueda ve que la descarga ya no está y no guarda nada.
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
      // Su videoclip, si tiene (siempre dentro de DATA_DIR/videos).
      if (r.track_id) await dropClip(r.track_id);
      db.prepare('DELETE FROM files WHERE path = ?').run(r.path);
      refreshAvailability(db);
      db.prepare('DELETE FROM downloads WHERE id = ?').run(id);
    },
  };
}
