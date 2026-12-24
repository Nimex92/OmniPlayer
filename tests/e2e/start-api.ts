/**
 * Arranca la API para las pruebas E2E con una biblioteca de prueba recién generada y una base de datos vacía.
 */
import { rmSync } from 'node:fs';
import { createServer } from 'node:http';
import { fileURLToPath } from 'node:url';
import { fakeDeezer } from '../fixtures/fake-deezer.ts';
import { makeAudio } from '../fixtures/make-audio.ts';
import { ADMIN, API_PORT, DEEZER_PORT, E2E_DATA, E2E_MUSIC, E2E_ROOT, WEB_PORT } from './env.ts';

rmSync(E2E_ROOT, { recursive: true, force: true });
let f = 300;
const add = (path: string, tags: Record<string, string>, opts: { seconds?: number; cover?: boolean } = {}) =>
  makeAudio(E2E_MUSIC, path, { freq: (f += 41), seconds: opts.seconds ?? 2, tags, cover: opts.cover ?? false });

add('Linkin Park/01.flac', { title: 'Papercut', artist: 'Linkin Park', album: 'Hybrid Theory', track: '1', date: '2000' }, { cover: true });
add('Linkin Park/02.flac', { title: 'One Step Closer', artist: 'Linkin Park', album: 'Hybrid Theory', track: '2', date: '2000' }, { cover: true });
add('Linkin Park/03.flac', { title: 'Numb', artist: 'Linkin Park', album: 'Meteora', track: '13', date: '2003' });
add('Sum 41/01.flac', { title: 'In Too Deep', artist: 'Sum 41', album: 'All Killer No Filler', track: '1' });
add('Sum 41/02.flac', { title: 'Fat Lip', artist: 'Sum 41', album: 'All Killer No Filler', track: '2' });
add('Ñandú/01.flac', { title: 'Viento', artist: 'Ñandú', album: 'Pampa', track: '1' });

// Deezer falso: las pruebas nunca salen a internet.
const deezerBase = `http://localhost:${DEEZER_PORT}`;
const deezer = fakeDeezer(deezerBase);
createServer(async (req, res) => {
  const r = await deezer.fetch(`${deezerBase}${req.url}`);
  res.writeHead(r.status, Object.fromEntries(r.headers));
  res.end(Buffer.from(await r.arrayBuffer()));
}).listen(DEEZER_PORT);

Object.assign(process.env, {
  DEEZER_API: deezerBase,
  // yt-dlp falso: las descargas tampoco salen a internet.
  YTDLP_BIN: fileURLToPath(new URL('../fixtures/fake-ytdlp.mjs', import.meta.url)),
  PORT: String(API_PORT),
  DATA_DIR: E2E_DATA,
  MUSIC_DIR: E2E_MUSIC,
  PUBLIC_URL: `http://localhost:${WEB_PORT}`,
  ADMIN_EMAIL: ADMIN.email,
  ADMIN_PASSWORD: ADMIN.password,
  HOME_PUBLIC_IP: '203.0.113.1',
});
await import('../../server/index.ts');
