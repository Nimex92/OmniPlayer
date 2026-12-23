import { tmpdir } from 'node:os';
import { join } from 'node:path';

/** Rutas y credenciales del entorno E2E (las comparten start-api.ts y las pruebas). */
export const E2E_ROOT = join(tmpdir(), 'omniplayer-e2e');
export const E2E_MUSIC = join(E2E_ROOT, 'music');
export const E2E_DATA = join(E2E_ROOT, 'data');
export const E2E_DB = join(E2E_DATA, 'db', 'omniplayer.db');
export const API_PORT = 4310;
export const WEB_PORT = 4311;
export const DEEZER_PORT = 4312;
export const ADMIN = { email: 'admin@test', password: 'admin-pass-123' };
