import { beforeAll, describe, expect, it } from 'vitest';
import { execFileSync } from 'node:child_process';
import { existsSync, readdirSync, statSync, writeFileSync, mkdtempSync } from 'node:fs';
import { join } from 'node:path';
import { tmpdir } from 'node:os';
import { parseRange } from '../../server/stream/range.ts';
import { chooseVariant, isHomeIp } from '../../server/stream/quality.ts';
import { TranscodeCache } from '../../server/stream/transcode-cache.ts';
import * as ffmpeg from '../../server/ffmpeg.ts';
import { scanLibrary } from '../../server/scanner/scan.ts';
import { makeAudio } from '../fixtures/make-audio.ts';
import { makeTestApp, tmpDir } from './helpers.ts';

describe('parseRange', () => {
  it('interpreta los rangos de los navegadores', () => {
    expect(parseRange('bytes=0-1', 1000)).toEqual({ start: 0, end: 1 });
    expect(parseRange('bytes=100-', 1000)).toEqual({ start: 100, end: 999 });
    expect(parseRange('bytes=-500', 1000)).toEqual({ start: 500, end: 999 });
    expect(parseRange('bytes=900-5000', 1000)).toEqual({ start: 900, end: 999 });
    expect(parseRange('bytes=99999999-', 1000)).toBe('unsatisfiable');
    expect(parseRange(undefined, 1000)).toBeNull();
    expect(parseRange('cosas', 1000)).toBeNull();
  });
});

describe('calidad', () => {
  const flac = { codec: 'flac', bitrate: 900 };
  const mp3 = { codec: 'mpeg 1 layer 3', bitrate: 128 };
  it('elige la variante', () => {
    expect(chooseVariant(flac, 'original', false)).toBe('original');
    expect(chooseVariant(flac, 'light', true)).toBe('light');
    expect(chooseVariant(flac, 'auto', true)).toBe('original');
    expect(chooseVariant(flac, 'auto', false)).toBe('light');
    expect(chooseVariant(mp3, 'light', false)).toBe('original');
    expect(chooseVariant({ codec: 'mpeg 1 layer 3', bitrate: 320 }, 'light', false)).toBe('light');
  });
  it('reconoce la red de casa', () => {
    expect(isHomeIp('192.168.1.50', ['192.168.1.0/24'], null)).toBe(true);
    expect(isHomeIp('::ffff:192.168.1.50', ['192.168.1.0/24'], null)).toBe(true);
    expect(isHomeIp('8.8.8.8', ['192.168.1.0/24'], null)).toBe(false);
    expect(isHomeIp('81.2.3.4', ['192.168.1.0/24'], '81.2.3.4')).toBe(true);
    expect(isHomeIp('', ['192.168.1.0/24'], null)).toBe(false);
  });
});

describe('caché de conversiones', () => {
  it('deduplica conversiones simultáneas y no deja restos si falla', async () => {
    const dir = mkdtempSync(join(tmpdir(), 'tc-'));
    const src = makeAudio(tmpDir(), 'a.flac', { seconds: 1 });
    let calls = 0;
    const cache = new TranscodeCache(dir, undefined, async (s, d) => {
      calls++;
      await ffmpeg.transcodeAac(s, d);
    });
    const [a, b] = await Promise.all([cache.get('a'.repeat(32), src), cache.get('a'.repeat(32), src)]);
    expect(a).toBe(b);
    expect(calls).toBe(1);
    const bad = join(tmpDir(), 'roto.flac');
    writeFileSync(bad, 'no es audio');
    await expect(cache.get('b'.repeat(32), bad)).rejects.toThrow();
    expect(readdirSync(dir).filter((f) => f.startsWith('b'))).toEqual([]);
  });

  it('respeta el tamaño máximo borrando lo más antiguo', async () => {
    const dir = mkdtempSync(join(tmpdir(), 'tc-'));
    const music = tmpDir();
    const cache = new TranscodeCache(dir, 1);
    await cache.get('c'.repeat(32), makeAudio(music, 'c.flac', { seconds: 1, freq: 300 }));
    await cache.get('d'.repeat(32), makeAudio(music, 'd.flac', { seconds: 1, freq: 400 }));
    expect(readdirSync(dir)).toEqual(['d'.repeat(32) + '.m4a']);
  });
});

describe('GET /tracks/{id}/stream', () => {
  let t: ReturnType<typeof makeTestApp>;
  let token: string;
  const ids: Record<string, string> = {};
  const sizes: Record<string, number> = {};

  beforeAll(async () => {
    const music = tmpDir();
    const files = {
      flac: makeAudio(music, 'A/flac.flac', { seconds: 2, freq: 330, tags: { title: 'flac', artist: 'A' } }),
      mp3: makeAudio(music, 'A/mp3.mp3', { format: 'mp3', seconds: 2, freq: 440, tags: { title: 'mp3', artist: 'A' } }),
      raro: makeAudio(music, "Ñandú/«x», 'y' #1?.flac", { seconds: 1, freq: 550, tags: { title: 'raro', artist: 'Ñandú' } }),
    };
    t = makeTestApp({ musicDir: music, env: { HOME_PUBLIC_IP: '81.2.3.4' } });
    await scanLibrary(t.db, t.config);
    for (const row of t.db.prepare('SELECT id, title FROM tracks').all() as { id: string; title: string }[]) ids[row.title] = row.id;
    for (const [k, f] of Object.entries(files)) sizes[k] = statSync(f).size;
    token = (await t.createUser()).token;
  });

  const stream = (title: string, query = '', headers: Record<string, string> = {}) =>
    t.request(`/api/v1/tracks/${ids[title]}/stream${query}`, { token, headers: { 'x-forwarded-for': '192.168.1.50', ...headers } });

  it('original sin Range devuelve el archivo entero', async () => {
    const res = await stream('flac', '?quality=original');
    expect(res.status).toBe(200);
    expect(res.headers.get('content-type')).toBe('audio/flac');
    expect(res.headers.get('accept-ranges')).toBe('bytes');
    expect(res.headers.get('x-omniplayer-variant')).toBe('original');
    expect(res.headers.get('cache-control')).toBe('private, max-age=86400');
    expect((await res.arrayBuffer()).byteLength).toBe(sizes.flac);
  });

  it('Range 0-1 devuelve 206 con 2 bytes', async () => {
    const res = await stream('flac', '?quality=original', { range: 'bytes=0-1' });
    expect(res.status).toBe(206);
    expect(res.headers.get('content-range')).toBe(`bytes 0-1/${sizes.flac}`);
    expect((await res.arrayBuffer()).byteLength).toBe(2);
  });

  it('Range fuera del archivo da 416', async () => {
    const res = await stream('flac', '?quality=original', { range: 'bytes=99999999-' });
    expect(res.status).toBe(416);
    expect(res.headers.get('content-range')).toBe(`bytes */${sizes.flac}`);
  });

  it('light de un FLAC es AAC en M4A', async () => {
    const res = await stream('flac', '?quality=light');
    expect(res.status).toBe(200);
    expect(res.headers.get('x-omniplayer-variant')).toBe('light');
    expect(res.headers.get('content-type')).toBe('audio/mp4');
    const out = join(tmpDir(), 'x.m4a');
    writeFileSync(out, new Uint8Array(await res.arrayBuffer()));
    expect(execFileSync('ffprobe', ['-v', 'error', '-select_streams', 'a:0', '-show_entries', 'stream=codec_name', '-of', 'csv=p=0', out]).toString().trim()).toBe('aac');
  });

  it('light de un MP3 de 128 kbps sirve el original', async () => {
    const res = await stream('mp3', '?quality=light');
    expect(res.headers.get('x-omniplayer-variant')).toBe('original');
    expect(res.headers.get('content-type')).toBe('audio/mpeg');
  });

  it('auto: original en casa, ligera fuera, original desde la IP pública de casa', async () => {
    expect((await stream('flac')).headers.get('x-omniplayer-variant')).toBe('original');
    expect((await stream('flac', '', { 'cf-connecting-ip': '8.8.8.8' })).headers.get('x-omniplayer-variant')).toBe('light');
    expect((await stream('flac', '', { 'cf-connecting-ip': '81.2.3.4' })).headers.get('x-omniplayer-variant')).toBe('original');
  });

  it('Range sobre la versión ligera', async () => {
    const res = await stream('flac', '?quality=light', { range: 'bytes=0-9' });
    expect(res.status).toBe(206);
    expect((await res.arrayBuffer()).byteLength).toBe(10);
  });

  it('nombre raro suena', async () => {
    const res = await stream('raro', '?quality=original');
    expect(res.status).toBe(200);
    expect((await res.arrayBuffer()).byteLength).toBe(sizes.raro);
  });

  it('pista no disponible o inexistente da 404', async () => {
    expect((await t.request(`/api/v1/tracks/${'0'.repeat(32)}/stream`, { token })).status).toBe(404);
  });

  it('archivo que ffmpeg no puede convertir da 500 y no deja restos', async () => {
    const id = 'e'.repeat(32);
    writeFileSync(join(t.config.musicDir, 'roto.flac'), 'no es audio');
    t.db.prepare("INSERT INTO tracks (id, available, title, codec, bitrate, added_at, updated_at) VALUES (?, 1, 'roto', 'flac', 900, 0, 0)").run(id);
    t.db.prepare("INSERT INTO files (path, track_id, size, mtime_ms, scanned_at) VALUES ('roto.flac', ?, 11, 0, 0)").run(id);
    const res = await t.request(`/api/v1/tracks/${id}/stream?quality=light`, { token });
    expect(res.status).toBe(500);
    expect(await res.json()).toEqual({ error: 'No se ha podido preparar la canción.' });
    expect(existsSync(join(t.config.transcodeDir, `${id}.m4a`))).toBe(false);
    expect(existsSync(join(t.config.transcodeDir, `${id}.m4a.part`))).toBe(false);
  });

  it('cookie sin Bearer funciona y un usuario desactivado da 401', async () => {
    const u = await t.createUser();
    const res = await t.request(`/api/v1/tracks/${ids.flac}/stream?quality=original`, { headers: { cookie: `op_session=${u.token}`, range: 'bytes=0-1' } });
    expect(res.status).toBe(206);
    t.db.prepare('UPDATE users SET disabled = 1 WHERE id = ?').run(u.id);
    expect((await t.request(`/api/v1/tracks/${ids.flac}/stream`, { token: u.token })).status).toBe(401);
  });
});

describe('límite de conversiones simultáneas', () => {
  it('nunca hay más de 2 ffmpeg a la vez', async () => {
    const dir = tmpDir();
    let running = 0;
    let peak = 0;
    const cache = new TranscodeCache(dir, undefined, async (_s, d) => {
      running++;
      peak = Math.max(peak, running);
      await new Promise((r) => setTimeout(r, 30));
      writeFileSync(d, 'aac');
      running--;
    });
    const paths = await Promise.all(Array.from({ length: 8 }, (_, i) => cache.get(`t${i}`, '/x.flac')));
    expect(paths).toHaveLength(8);
    expect(peak).toBe(2);
  });
});
