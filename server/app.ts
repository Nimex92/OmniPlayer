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
import { homePublicIpResolver } from './stream/quality.ts';

export interface AppDeps {
  db: DatabaseSync;
  config: Config;
  now?: () => number;
  /** Reescaneo de la biblioteca (por defecto, scanLibrary sobre esta base y configuración). */
  scan?: () => Promise<ScanResult>;
  /** IP pública de casa (por defecto: HOME_PUBLIC_IP o ipify). */
  homePublicIp?: () => Promise<string | null>;
}

export function createApp(deps: AppDeps): Hono<AppEnv> {
  const now = deps.now ?? Date.now;
  const auth = makeAuth(deps.db, now);
  const api = new Hono<AppEnv>();
  api.get('/health', (c) => c.json({ ok: true }));
  api.route('/', auth.routes);
  api.route('/', libraryRoutes(deps.db, deps.config, auth));
  api.route('/', streamRoutes(deps.db, deps.config, auth, deps.homePublicIp ?? homePublicIpResolver(deps.config.homePublicIp)));
  api.route('/', playRoutes(deps.db, auth));
  api.route('/', meRoutes(deps.db, auth, now));
  api.route('/', uploadRoutes(deps.db, deps.config, auth, now));
  api.route('/', adminRoutes(deps.db, deps.config, auth, now, deps.scan ?? (() => scanLibrary(deps.db, deps.config))));

  const app = new Hono<AppEnv>();
  app.onError(errorHandler);
  app.notFound((c) => (c.req.path.startsWith('/api/') ? errorHandler(new HttpError(404, 'No existe.'), c) : c.text('No existe.', 404)));
  app.route('/api/v1', api);
  return app;
}
