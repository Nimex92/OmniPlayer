import { mkdtempSync } from 'node:fs';
import type { AddressInfo } from 'node:net';
import type { Hono } from 'hono';
import { serve } from '@hono/node-server';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { loadConfig, type Config } from '../../server/config.ts';
import { openDatabase, type Role } from '../../server/db.ts';
import { createApp, type AppDeps } from '../../server/app.ts';
import { hashPassword, newId } from '../../server/security.ts';
import { makeDeezer } from '../../server/recs/deezer.ts';
import type { AppEnv } from '../../server/auth.ts';
import { makeWss } from '../../server/devices/socket.ts';

export const PASSWORD = 'password-123';

export function tmpDir(): string {
  return mkdtempSync(join(tmpdir(), 'omniplayer-'));
}

export interface TestAppOptions extends Partial<Omit<AppDeps, 'db' | 'config'>> {
  env?: Record<string, string>;
  musicDir?: string;
  /** Deezer falso (tests/fixtures/fake-deezer.ts). Sin él, Deezer está apagado: los tests nunca salen a internet. */
  deezerFetch?: typeof fetch;
}

export function makeTestApp(opts: TestAppOptions = {}) {
  const config: Config = loadConfig({ DATA_DIR: tmpDir(), MUSIC_DIR: opts.musicDir ?? tmpDir(), PUBLIC_URL: 'https://musica.test', DEEZER_API: 'off', YTDLP_BIN: 'off', ...opts.env });
  const db = openDatabase(config.dbPath);
  const { env: _env, musicDir: _m, deezerFetch, ...rest } = opts;
  const deezer = deezerFetch ? makeDeezer(db, { base: 'http://deezer.test', dir: config.deezerDir, fetch: deezerFetch, now: rest.now, delayMs: 0 }) : undefined;
  const app = createApp({ db, config, deezer, ...rest });

  const request = (path: string, init: RequestInit & { token?: string; json?: unknown } = {}) => {
    const headers = new Headers(init.headers);
    if (init.token) headers.set('authorization', `Bearer ${init.token}`);
    let body = init.body;
    if (init.json !== undefined) {
      headers.set('content-type', 'application/json');
      body = JSON.stringify(init.json);
    }
    return app.request(path, { ...init, headers, body });
  };

  const login = async (email: string, password = PASSWORD): Promise<string> => {
    const res = await request('/api/v1/auth/login', { method: 'POST', json: { email, password } });
    if (res.status !== 200) throw new Error(`login ${res.status}`);
    return ((await res.json()) as { token: string }).token;
  };

  let n = 0;
  const createUser = async (role: Role = 'user', email = `u${++n}@test`): Promise<{ id: string; email: string; token: string }> => {
    const id = newId();
    db.prepare('INSERT INTO users (id, email, name, role, password_hash, created_at) VALUES (?, ?, ?, ?, ?, ?)').run(
      id, email, email.split('@')[0]!, role, await hashPassword(PASSWORD), Date.now(),
    );
    return { id, email, token: await login(email) };
  };

  return { app, db, config, request, login, createUser };
}

/** La app escuchando de verdad (puerto libre en 127.0.0.1) y con WebSocket, como en `server/index.ts`. */
export function listen(app: Hono<AppEnv>): Promise<{ url: string; close(): Promise<void> }> {
  const wss = makeWss();
  return new Promise((resolve) => {
    const server = serve({ fetch: app.fetch, port: 0, hostname: '127.0.0.1', websocket: { server: wss } }, (info: AddressInfo) => {
      resolve({
        url: `ws://127.0.0.1:${info.port}`,
        close: () =>
          new Promise<void>((done) => {
            for (const ws of wss.clients) ws.terminate();
            server.close(() => done());
            if ('closeAllConnections' in server) server.closeAllConnections();
          }),
      });
    });
  });
}
