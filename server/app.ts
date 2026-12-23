import { Hono } from 'hono';
import type { DatabaseSync } from 'node:sqlite';
import type { Config } from './config.ts';
import { errorHandler, HttpError } from './http.ts';
import { makeAuth, type AppEnv } from './auth.ts';
import type { ScanResult } from './scanner/scan.ts';
import { libraryRoutes } from './library/routes.ts';

export interface AppDeps {
  db: DatabaseSync;
  config: Config;
  now?: () => number;
  /** Reescaneo de la biblioteca (por defecto, scanLibrary sobre esta base y configuración). */
  scan?: () => Promise<ScanResult>;
}

export function createApp(deps: AppDeps): Hono<AppEnv> {
  const now = deps.now ?? Date.now;
  const auth = makeAuth(deps.db, now);
  const api = new Hono<AppEnv>();
  api.get('/health', (c) => c.json({ ok: true }));
  api.route('/', auth.routes);
  api.route('/', libraryRoutes(deps.db, deps.config, auth));

  const app = new Hono<AppEnv>();
  app.onError(errorHandler);
  app.notFound((c) => (c.req.path.startsWith('/api/') ? errorHandler(new HttpError(404, 'No existe.'), c) : c.text('No existe.', 404)));
  app.route('/api/v1', api);
  return app;
}
