import { Hono } from 'hono';
import { existsSync } from 'node:fs';
import { extname, join } from 'node:path';
import type { DatabaseSync } from 'node:sqlite';
import type { Config } from '../config.ts';
import type { AppEnv, Auth } from '../auth.ts';
import { HttpError, clientIp } from '../http.ts';
import { sendFileRange } from './range.ts';
import { chooseVariant, isHomeIp, parseQuality } from './quality.ts';
import { TranscodeCache } from './transcode-cache.ts';

const MIME: Record<string, string> = {
  '.flac': 'audio/flac', '.mp3': 'audio/mpeg', '.m4a': 'audio/mp4', '.ogg': 'audio/ogg', '.opus': 'audio/ogg', '.wav': 'audio/wav',
};

export function streamRoutes(db: DatabaseSync, config: Config, auth: Auth, homePublicIp: () => Promise<string | null>, cache = new TranscodeCache(config.transcodeDir)): Hono<AppEnv> {
  const r = new Hono<AppEnv>();
  const trackQ = db.prepare('SELECT id, codec, bitrate FROM tracks WHERE id = ? AND available = 1');
  const filesQ = db.prepare('SELECT path FROM files WHERE track_id = ? ORDER BY path');

  r.get('/tracks/:id/stream', auth.requireUser, async (c) => {
    const track = trackQ.get(c.req.param('id')) as { id: string; codec: string | null; bitrate: number | null } | undefined;
    if (!track) throw new HttpError(404, 'No existe esa canción.');
    const src = (filesQ.all(track.id) as { path: string }[]).map((f) => join(config.musicDir, f.path)).find((p) => existsSync(p));
    if (!src) throw new HttpError(404, 'El archivo de esta canción ya no está en el servidor.');

    const quality = parseQuality(c.req.query('quality'));
    const ip = clientIp(c);
    // Solo se pregunta la IP pública de casa si hace falta (auto y no viene de la LAN).
    const home = quality === 'auto' && (isHomeIp(ip, config.homeNetworks, null) || isHomeIp(ip, [], await homePublicIp()));
    const variant = chooseVariant(track, quality, home);

    let path = src;
    let type = MIME[extname(src).toLowerCase()] ?? 'application/octet-stream';
    if (variant === 'light') {
      try {
        path = await cache.get(track.id, src);
      } catch (e) {
        console.error(`No se ha podido convertir ${src}:`, e);
        throw new HttpError(500, 'No se ha podido preparar la canción.');
      }
      type = 'audio/mp4';
    }
    return sendFileRange(path, c.req.header('range'), {
      'content-type': type,
      'cache-control': 'private, max-age=86400',
      'x-omniplayer-variant': variant,
    });
  });

  return r;
}
