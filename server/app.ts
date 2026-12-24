import { Hono } from 'hono';
import type { DatabaseSync } from 'node:sqlite';
import type { Config } from './config.ts';
import { errorHandler, HttpError } from './http.ts';
import { makeAuth, type AppEnv } from './auth.ts';
import { scanLibrary, type ScanResult } from './scanner/scan.ts';
import { adminRoutes } from './admin/routes.ts';
import { uploadRoutes } from './admin/uploads.ts';
import { libraryRoutes } from './library/routes.ts';
import { streamRoutes } from './stream/routes.ts';
import { playRoutes } from './plays/routes.ts';
import { meRoutes } from './me/routes.ts';
import { recsRoutes } from './recs/routes.ts';
import { discoverRoutes } from './recs/discover.ts';
import { makeDeezer, type Deezer } from './recs/deezer.ts';
import { homePublicIpResolver } from './stream/quality.ts';
import { makeYtdlp, type Ytdlp } from './downloads/ytdlp.ts';
import { makeDownloader } from './downloads/queue.ts';
import { profileRoutes } from './profile/routes.ts';
import { downloadRoutes } from './downloads/routes.ts';
import { makeHub, type Hub } from './devices/hub.ts';
import { deviceRoutes } from './devices/routes.ts';
import { loadPlayback, playbackFrom, tracksByIds } from './me/playback.ts';
import { HELLO_TIMEOUT_MS, PING_EVERY_MS } from '../src/api/devices.ts';

export interface AppDeps {
  db: DatabaseSync;
  config: Config;
  now?: () => number;
  /** Reescaneo de la biblioteca (por defecto, scanLibrary sobre esta base y configuración). */
  scan?: () => Promise<ScanResult>;
  /** IP pública de casa (por defecto: HOME_PUBLIC_IP o ipify). */
  homePublicIp?: () => Promise<string | null>;
  /** Cliente de Deezer (por defecto, el de DEEZER_API; null si está apagado). */
  deezer?: Deezer | null;
  /** yt-dlp (por defecto, el de YTDLP_BIN; null si está apagado). */
  ytdlp?: Ytdlp | null;
  /** Canal de dispositivos (por defecto un hub nuevo, `HELLO_TIMEOUT_MS` y un barrido cada `PING_EVERY_MS`). */
  devices?: { hub?: Hub; helloTimeoutMs?: number; sweepEveryMs?: number };
}

export function createApp(deps: AppDeps): Hono<AppEnv> {
  const now = deps.now ?? Date.now;
  const auth = makeAuth(deps.db, now);
  const deezer =
    deps.deezer !== undefined ? deps.deezer : deps.config.deezerApi ? makeDeezer(deps.db, { base: deps.config.deezerApi, dir: deps.config.deezerDir, now }) : null;
  const ytdlp = deps.ytdlp !== undefined ? deps.ytdlp : deps.config.ytdlpBin ? makeYtdlp({ bin: deps.config.ytdlpBin }) : null;
  const downloader = makeDownloader({ db: deps.db, config: deps.config, deezer, ytdlp, now });
  const hub =
    deps.devices?.hub ??
    makeHub({
      now,
      tracks: (ids) => tracksByIds(deps.db, ids),
      playback: (q) => playbackFrom(deps.db, q),
      saved: (userId) => loadPlayback(deps.db, userId),
      sessionValid: auth.sessionValid,
    });
  const api = new Hono<AppEnv>();
  api.get('/health', (c) => c.json({ ok: true }));
  api.route('/', auth.routes);
  api.route('/', libraryRoutes(deps.db, deps.config, auth));
  api.route('/', streamRoutes(deps.db, deps.config, auth, deps.homePublicIp ?? homePublicIpResolver(deps.config.homePublicIp)));
  api.route('/', playRoutes(deps.db, auth));
  api.route('/', meRoutes(deps.db, auth, now));
  api.route('/', profileRoutes(deps.db, deps.config, auth, now));
  api.route('/', recsRoutes(deps.db, auth, now, deezer ?? undefined));
  api.route('/', discoverRoutes(deps.db, auth, now, deezer));
  api.route('/', downloadRoutes(deps.db, deps.config, auth, downloader));
  api.route('/', uploadRoutes(deps.db, deps.config, auth, now));
  api.route('/', deviceRoutes(hub, auth, { helloTimeoutMs: deps.devices?.helloTimeoutMs ?? HELLO_TIMEOUT_MS, sweepEveryMs: deps.devices?.sweepEveryMs ?? PING_EVERY_MS }));
  api.route('/', adminRoutes(deps.db, deps.config, auth, now, deps.scan ?? (() => scanLibrary(deps.db, deps.config))));

  const app = new Hono<AppEnv>();
  app.onError(errorHandler);
  app.notFound((c) => (c.req.path.startsWith('/api/') ? errorHandler(new HttpError(404, 'No existe.'), c) : c.text('No existe.', 404)));
  app.route('/api/v1', api);
  return app;
}
