import { beforeEach, describe, expect, it } from 'vitest';
import { existsSync, readFileSync, readdirSync, statSync, writeFileSync } from 'node:fs';
import { join, resolve, sep } from 'node:path';
import { makeAudio } from '../fixtures/make-audio.ts';
import { makeTestApp, tmpDir } from './helpers.ts';
import { sanitizeSegment } from '../../server/admin/placement.ts';

let t: ReturnType<typeof makeTestApp>;
let token: string;
let freq = 200;

beforeEach(async () => {
  t = makeTestApp();
  token = (await t.createUser('admin')).token;
});

/** Sube un archivo en trozos y lo completa. */
async function upload(file: string, relativePath: string, chunk = 4096) {
  const data = readFileSync(file);
  const start = await t.request('/api/v1/admin/uploads', { method: 'POST', token, json: { name: relativePath.split('/').pop(), relativePath, size: data.length } });
  expect(start.status).toBe(200);
  const { id, received } = (await start.json()) as { id: string; received: number };
  for (let off = received; off < data.length; off += chunk) {
    const res = await t.request(`/api/v1/admin/uploads/${id}?offset=${off}`, { method: 'PUT', token, body: data.subarray(off, off + chunk), headers: { 'content-type': 'application/octet-stream' } });
    expect(res.status).toBe(200);
  }
  const done = await t.request(`/api/v1/admin/uploads/${id}/complete`, { method: 'POST', token });
  return (await done.json()) as { status: string; path?: string; trackId?: string; reason?: string };
}

const song = (tags: Record<string, string> | undefined, name = 'cancion.flac', format: 'flac' | 'mp3' = 'flac') =>
  makeAudio(tmpDir(), name, { format, seconds: 1, freq: (freq += 23), tags });

describe('subir música', () => {
  it('sube en trozos, coloca por etiquetas y aparece en la biblioteca', async () => {
    const r = await upload(song({ title: 'Numb', artist: 'Linkin Park', album: 'Meteora' }), 'mis cosas/01 numb.flac');
    expect(r).toMatchObject({ status: 'added', path: 'Linkin Park/Meteora/01 numb.flac' });
    expect(existsSync(join(t.config.musicDir, 'Linkin Park/Meteora/01 numb.flac'))).toBe(true);
    expect((statSync(join(t.config.musicDir, 'Linkin Park/Meteora/01 numb.flac')).mode & 0o777).toString(8)).toBe('664');
    const albums = (await (await t.request('/api/v1/albums', { token })).json()) as { items: { title: string }[] };
    expect(albums.items.map((a) => a.title)).toEqual(['Meteora']);
    expect(readdirSync(t.config.uploadDir)).toEqual([]);
  });

  it('un offset incorrecto da 409 con lo recibido', async () => {
    const { id } = (await (await t.request('/api/v1/admin/uploads', { method: 'POST', token, json: { name: 'a.flac', relativePath: 'a.flac', size: 100 } })).json()) as { id: string };
    const res = await t.request(`/api/v1/admin/uploads/${id}?offset=50`, { method: 'PUT', token, body: new Uint8Array(10) });
    expect(res.status).toBe(409);
    expect(await res.json()).toMatchObject({ received: 0 });
  });

  it('reanudar devuelve lo ya recibido', async () => {
    const body = { name: 'a.flac', relativePath: 'x/a.flac', size: 100 };
    const { id } = (await (await t.request('/api/v1/admin/uploads', { method: 'POST', token, json: body })).json()) as { id: string };
    await t.request(`/api/v1/admin/uploads/${id}?offset=0`, { method: 'PUT', token, body: new Uint8Array(40) });
    const again = (await (await t.request('/api/v1/admin/uploads', { method: 'POST', token, json: body })).json()) as { id: string; received: number };
    expect(again).toEqual({ id, received: 40 });
  });

  it('un trozo de más de 8 MiB da 413', async () => {
    const { id } = (await (await t.request('/api/v1/admin/uploads', { method: 'POST', token, json: { name: 'a.flac', relativePath: 'a.flac', size: 20 * 1024 * 1024 } })).json()) as { id: string };
    const res = await t.request(`/api/v1/admin/uploads/${id}?offset=0`, { method: 'PUT', token, body: new Uint8Array(8 * 1024 * 1024 + 1) });
    expect(res.status).toBe(413);
  });

  it('pasarse del tamaño anunciado da 400', async () => {
    const { id } = (await (await t.request('/api/v1/admin/uploads', { method: 'POST', token, json: { name: 'a.flac', relativePath: 'a.flac', size: 10 } })).json()) as { id: string };
    expect((await t.request(`/api/v1/admin/uploads/${id}?offset=0`, { method: 'PUT', token, body: new Uint8Array(11) })).status).toBe(400);
  });

  it('completar antes de recibirlo todo da 409', async () => {
    const { id } = (await (await t.request('/api/v1/admin/uploads', { method: 'POST', token, json: { name: 'a.flac', relativePath: 'a.flac', size: 10 } })).json()) as { id: string };
    expect((await t.request(`/api/v1/admin/uploads/${id}/complete`, { method: 'POST', token })).status).toBe(409);
  });

  it('un duplicado se descarta sin crear archivo', async () => {
    const f = song({ title: 'X', artist: 'A', album: 'B' });
    await upload(f, 'x.flac');
    const r = await upload(f, 'otra/x.flac');
    expect(r.status).toBe('duplicate');
    expect(readdirSync(join(t.config.musicDir, 'A/B'))).toEqual(['x.flac']);
  });

  it('sin etiquetas va a _sin_identificar', async () => {
    const r = await upload(song(undefined, 'raro.mp3', 'mp3'), 'raro.mp3');
    expect(r).toMatchObject({ status: 'added', path: '_sin_identificar/raro.mp3' });
  });

  it('nunca sobrescribe: añade (2)', async () => {
    await upload(song({ title: 'X', artist: 'A', album: 'B' }), 'x.flac');
    const r = await upload(song({ title: 'Y', artist: 'A', album: 'B' }), 'x.flac');
    expect(r).toMatchObject({ status: 'added', path: 'A/B/x (2).flac' });
  });

  it('etiquetas hostiles no salen de la carpeta de música', async () => {
    const r = await upload(song({ title: 'X', artist: '../../etc', album: 'a/b' }), '../../../evil.flac');
    expect(r.status).toBe('added');
    const abs = resolve(t.config.musicDir, r.path!);
    expect(abs.startsWith(resolve(t.config.musicDir) + sep)).toBe(true);
    expect(r.path!.split('/')).toHaveLength(3);
    expect(r.path).not.toContain('..');
  });

  it('extensión no admitida se rechaza', async () => {
    const f = join(tmpDir(), 'virus.exe');
    writeFileSync(f, 'MZ');
    const r = await upload(f, 'virus.exe');
    expect(r).toEqual({ status: 'rejected', reason: 'Formato no admitido.' });
    expect(readdirSync(t.config.musicDir)).toEqual([]);
  });

  it('un archivo con extensión de audio que no es audio se rechaza', async () => {
    const f = join(tmpDir(), 'falso.flac');
    writeFileSync(f, 'no soy audio');
    const r = await upload(f, 'falso.flac');
    expect(r.status).toBe('rejected');
    expect(readdirSync(t.config.musicDir)).toEqual([]);
  });

  it('nombre raro se coloca bien', async () => {
    const r = await upload(song({ title: 'Z', artist: 'Ñandú', album: 'Pampa' }), "«x», 'y' #1?.flac");
    expect(r).toMatchObject({ status: 'added', path: "Ñandú/Pampa/«x», 'y' #1.flac" });
  });

  it('dos subidas a la vez con el mismo nombre de destino se guardan las dos', async () => {
    const a = song({ title: 'Intro', artist: 'A', album: 'B' });
    const b = song({ title: 'Intro 2', artist: 'A', album: 'B' });
    const [ra, rb] = await Promise.all([upload(a, 'CD1/01 Intro.flac'), upload(b, 'CD2/01 Intro.flac')]);
    expect([ra.status, rb.status]).toEqual(['added', 'added']);
    expect(readdirSync(join(t.config.musicDir, 'A/B')).toSorted()).toEqual(['01 Intro (2).flac', '01 Intro.flac']);
  });

  it('si no se puede guardar, responde «rechazada» en vez de un error 500', async () => {
    writeFileSync(join(t.config.musicDir, 'Bloqueo'), 'soy un archivo, no una carpeta');
    const r = await upload(song({ title: 'X', artist: 'Bloqueo', album: 'B' }), 'x.flac');
    expect(r.status).toBe('rejected');
    expect(r.reason).toMatch(/No se ha podido guardar/);
  });

  it('un usuario normal recibe 403', async () => {
    const u = await t.createUser();
    expect((await t.request('/api/v1/admin/uploads', { method: 'POST', token: u.token, json: { name: 'a', relativePath: 'a', size: 1 } })).status).toBe(403);
  });

  it('cancelar borra lo recibido', async () => {
    const { id } = (await (await t.request('/api/v1/admin/uploads', { method: 'POST', token, json: { name: 'a.flac', relativePath: 'a.flac', size: 100 } })).json()) as { id: string };
    await t.request(`/api/v1/admin/uploads/${id}?offset=0`, { method: 'PUT', token, body: new Uint8Array(10) });
    expect((await t.request(`/api/v1/admin/uploads/${id}`, { method: 'DELETE', token })).status).toBe(204);
    expect(readdirSync(t.config.uploadDir)).toEqual([]);
  });
});

describe('sanitizeSegment', () => {
  it('limpia segmentos de ruta', () => {
    expect(sanitizeSegment('..')).toBe('_');
    expect(sanitizeSegment('.')).toBe('_');
    expect(sanitizeSegment('  ')).toBe('_');
    expect(sanitizeSegment('a/b\\c:d*e?f"g<h>i|j')).toBe('abcdefghij');
    expect(sanitizeSegment('.oculto. ')).toBe('oculto');
    expect(sanitizeSegment('x'.repeat(300))).toHaveLength(120);
  });

  it('corta por bytes sin partir emojis', () => {
    const cut = sanitizeSegment('😀'.repeat(100));
    expect(Buffer.byteLength(cut)).toBeLessThanOrEqual(200);
    expect(cut).toBe('😀'.repeat(50));
    expect(Buffer.byteLength(sanitizeSegment('音'.repeat(150)))).toBeLessThanOrEqual(200);
  });
});

describe('limpieza', () => {
  it('borra las subidas a medias de hace más de 7 días', async () => {
    const { cleanStaleUploads } = await import('../../server/admin/uploads.ts');
    const { utimesSync } = await import('node:fs');
    const old = join(t.config.uploadDir, 'viejo.part');
    const fresh = join(t.config.uploadDir, 'nuevo.part');
    writeFileSync(old, 'x');
    writeFileSync(fresh, 'x');
    const eightDaysAgo = (Date.now() - 8 * 86_400_000) / 1000;
    utimesSync(old, eightDaysAgo, eightDaysAgo);
    await cleanStaleUploads(t.config);
    expect(readdirSync(t.config.uploadDir)).toEqual(['nuevo.part']);
  });
});
