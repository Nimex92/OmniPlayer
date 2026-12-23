import { beforeAll, describe, expect, it } from 'vitest';
import type { DiscoverArtist, ExternalArtist, ExternalTrack, WishlistItem } from '../../src/api/types.ts';
import { scanLibrary } from '../../server/scanner/scan.ts';
import { makeAudio } from '../fixtures/make-audio.ts';
import { fakeDeezer, type FakeDeezer } from '../fixtures/fake-deezer.ts';
import { makeTestApp, tmpDir } from './helpers.ts';

let t: ReturnType<typeof makeTestApp>;
let fake: FakeDeezer;
let me: { id: string; token: string };
let fresh: { id: string; token: string };
const id = {} as Record<string, string>;
const clock = Date.UTC(2026, 11, 24, 12);

const call = async <T = unknown>(token: string, path: string, init: { method?: string; headers?: Record<string, string> } = {}, status = 200): Promise<T> => {
  const res = await t.request(`/api/v1${path}`, { token, ...init });
  expect(res.status, `${init.method ?? 'GET'} ${path}`).toBe(status);
  return (res.status === 204 ? undefined : await res.json()) as T;
};
const play = (user: string, title: string, times: number) => {
  for (let i = 0; i < times; i++) {
    t.db.prepare('INSERT INTO plays (user_id, track_id, started_at, ms_played, completed, client) VALUES (?, ?, ?, 200000, 1, ?)').run(user, id[title]!, clock - 3_600_000 - i, 'web');
  }
};

beforeAll(async () => {
  const music = tmpDir();
  let f = 500;
  const add = (title: string, artist: string, album: string) =>
    makeAudio(music, `${artist}/${title}.flac`, { freq: (f += 37), seconds: 1, tags: { title, artist, album, genre: 'Rock' } });
  add('Papercut', 'Linkin Park', 'Hybrid Theory');
  add('Numb', 'Linkin Park', 'Meteora');
  add('Faint', 'Linkin Park', 'Meteora');
  add('Fat Lip', 'Sum 41', 'All Killer No Filler');
  add('Viento', 'Ñandú', 'Pampa');
  fake = fakeDeezer();
  t = makeTestApp({ musicDir: music, now: () => clock, deezerFetch: fake.fetch });
  await scanLibrary(t.db, t.config);
  for (const r of t.db.prepare('SELECT id, title FROM tracks').all() as { id: string; title: string }[]) id[r.title] = r.id;
  me = await t.createUser();
  fresh = await t.createUser();
  play(me.id, 'Papercut', 3);
});

describe('descubre fuera de tu biblioteca', () => {
  it('parecidos a tus artistas que no tienes, con el porqué', async () => {
    const { artists } = await call<{ artists: DiscoverArtist[] }>(me.token, '/me/discover');
    expect(artists.map((a) => a.name)).toEqual(['Evanescence', 'Papa Roach', 'The Offspring']);
    expect(artists[0]!.because).toEqual(['Linkin Park']);
    expect(artists[0]!.deezerId).toBe(94);
  });

  it('los que salen por varios de tus artistas van primero', async () => {
    play(me.id, 'Fat Lip', 2);
    const { artists } = await call<{ artists: DiscoverArtist[] }>(me.token, '/me/discover');
    expect(artists[0]!.name).toBe('The Offspring');
    expect(artists[0]!.because.toSorted()).toEqual(['Linkin Park', 'Sum 41']);
    t.db.prepare('DELETE FROM plays WHERE track_id = ?').run(id['Fat Lip']!);
  });

  it('sin historial, a partir de los artistas con más canciones', async () => {
    const { artists } = await call<{ artists: DiscoverArtist[] }>(fresh.token, '/me/discover');
    expect(artists.map((a) => a.name)).toContain('Evanescence');
  });

  it('si Deezer está caído, lista vacía (y el fallo no se guarda)', async () => {
    t.db.exec('DELETE FROM deezer_cache; DELETE FROM deezer_artists;');
    fake.down = true;
    expect((await call<{ artists: DiscoverArtist[] }>(me.token, '/me/discover')).artists).toEqual([]);
    fake.down = false;
    expect((await call<{ artists: DiscoverArtist[] }>(me.token, '/me/discover')).artists.length).toBe(3);
  });
});

describe('artista de fuera', () => {
  it('nombre, fans y sus canciones más conocidas', async () => {
    const r = await call<{ artist: ExternalArtist; tracks: ExternalTrack[] }>(me.token, '/discover/artists/94');
    expect(r.artist).toEqual({ deezerId: 94, name: 'Evanescence', fans: 5_000_000 });
    expect(r.tracks.map((x) => x.title)).toEqual(['Bring Me to Life', 'Going Under']);
    expect(r.tracks[0]).toEqual({ deezerId: 9401, title: 'Bring Me to Life', artist: 'Evanescence', album: 'Fallen', durationMs: 236_000, inWishlist: false });
  });

  it('ids raros: 400; que no existen: 404', async () => {
    await call(me.token, '/discover/artists/abc', {}, 400);
    await call(me.token, '/discover/artists/12345', {}, 404);
    await call(me.token, '/discover/tracks/..%2F..%2Fetc/preview', {}, 400);
  });

  it('foto y portada pasan por el servidor', async () => {
    for (const path of ['/discover/artists/94/picture', '/discover/tracks/9401/cover']) {
      const res = await t.request(`/api/v1${path}`, { token: me.token });
      expect(res.status, path).toBe(200);
      expect(res.headers.get('content-type')).toBe('image/jpeg');
    }
  });

  it('fragmento de 30 s, con rangos (Safari los necesita), pidiendo siempre el enlace fresco', async () => {
    const before = fake.calls.filter((c) => c === '/track/9401').length;
    const res = await t.request('/api/v1/discover/tracks/9401/preview', { token: me.token });
    expect(res.status).toBe(200);
    expect(res.headers.get('content-type')).toBe('audio/mpeg');
    expect(res.headers.get('accept-ranges')).toBe('bytes');
    const part = await t.request('/api/v1/discover/tracks/9401/preview', { token: me.token, headers: { range: 'bytes=0-9' } });
    expect(part.status).toBe(206);
    expect((await part.arrayBuffer()).byteLength).toBe(10);
    // La segunda vez sirve el archivo guardado; la primera pidió la canción a Deezer sin caché.
    expect(fake.calls.filter((c) => c === '/track/9401').length).toBe(before + 1);
  });

  it('sin sesión, 401', async () => {
    expect((await t.request('/api/v1/discover/artists/94')).status).toBe(401);
    expect((await t.request('/api/v1/me/discover')).status).toBe(401);
  });
});

describe('lista de deseos', () => {
  it('apuntar, ver (lo último primero), marcar en la página del artista y quitar; cada cual la suya', async () => {
    await call(me.token, '/me/wishlist/9402', { method: 'PUT' }, 204);
    await call(me.token, '/me/wishlist/9401', { method: 'PUT' }, 204);
    await call(me.token, '/me/wishlist/9401', { method: 'PUT' }, 204);
    const { items } = await call<{ items: WishlistItem[] }>(me.token, '/me/wishlist');
    expect(items.map((x) => x.title)).toEqual(['Bring Me to Life', 'Going Under']);
    expect(items[0]).toMatchObject({ deezerTrackId: 9401, artist: 'Evanescence', album: 'Fallen', durationMs: 236_000, status: 'pending' });
    const page = await call<{ tracks: ExternalTrack[] }>(me.token, '/discover/artists/94');
    expect(page.tracks.map((x) => x.inWishlist)).toEqual([true, true]);
    expect((await call<{ items: WishlistItem[] }>(fresh.token, '/me/wishlist')).items).toEqual([]);
    await call(me.token, '/me/wishlist/9402', { method: 'DELETE' }, 204);
    expect((await call<{ items: WishlistItem[] }>(me.token, '/me/wishlist')).items.map((x) => x.deezerTrackId)).toEqual([9401]);
  });

  it('una canción que Deezer no tiene da 404', async () => {
    await call(me.token, '/me/wishlist/9999', { method: 'PUT' }, 404);
  });
});

describe('con Deezer apagado', () => {
  it('descubre vacío y las páginas de fuera responden 503', async () => {
    const off = makeTestApp();
    const u = await off.createUser();
    const res = await off.request('/api/v1/me/discover', { token: u.token });
    expect(res.status).toBe(200);
    expect(await res.json()).toEqual({ artists: [] });
    expect((await off.request('/api/v1/discover/artists/94', { token: u.token })).status).toBe(503);
  });
});
