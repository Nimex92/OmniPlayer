import { beforeAll, describe, expect, it } from 'vitest';
import type { Album, Artist, Page, SearchResult, Track } from '../../src/api/types.ts';
import { scanLibrary } from '../../server/scanner/scan.ts';
import { makeAudio } from '../fixtures/make-audio.ts';
import { makeTestApp, tmpDir } from './helpers.ts';

let t: ReturnType<typeof makeTestApp>;
let token: string;
const get = async <T>(path: string): Promise<T> => {
  const res = await t.request(path, { token });
  expect(res.status, path).toBe(200);
  return (await res.json()) as T;
};

beforeAll(async () => {
  const music = tmpDir();
  let f = 300;
  const add = (path: string, tags: Record<string, string>, cover = false) => makeAudio(music, path, { freq: (f += 37), seconds: 1, tags, cover });
  add('Linkin Park/a.flac', { title: 'Numb', artist: 'Linkin Park', album: 'Meteora', track: '13', date: '2003' }, true);
  add('Linkin Park/b.flac', { title: 'Faint', artist: 'Linkin Park', album: 'Meteora', track: '7' });
  add('Linkin Park/c.flac', { title: 'Papercut', artist: 'Linkin Park', album: 'Hybrid Theory', track: '1' });
  add('David Guetta/d1.flac', { title: 'Uno-nueve', artist: 'David Guetta', album: 'Doble', track: '9', disc: '1' });
  add('David Guetta/d2.flac', { title: 'Dos-uno', artist: 'David Guetta', album: 'Doble', track: '1', disc: '2' });
  add('David Guetta/suelta.flac', { title: 'Suelta', artist: 'David Guetta' });
  add('Ñandú/x.flac', { title: 'Canción', artist: 'Ñandú', album: 'Pampa' });
  add('Gone/x.flac', { title: 'Borrada', artist: 'Gone', album: 'Nada' });
  t = makeTestApp({ musicDir: music });
  await scanLibrary(t.db, t.config);
  t.db.prepare("UPDATE tracks SET available = 0 WHERE title = 'Borrada'").run();
  token = (await t.createUser()).token;
});

describe('biblioteca', () => {
  it('artistas con contadores, en orden alfabético', async () => {
    const { items } = await get<{ items: Artist[] }>('/api/v1/artists');
    expect(items.map((a) => [a.name, a.albumCount, a.trackCount])).toEqual([
      ['David Guetta', 2, 3],
      ['Linkin Park', 2, 3],
      ['Ñandú', 1, 1],
    ]);
  });

  it('ficha de artista con sus álbumes', async () => {
    const { items } = await get<{ items: Artist[] }>('/api/v1/artists');
    const lp = items.find((a) => a.name === 'Linkin Park')!;
    const r = await get<{ artist: Artist; albums: Album[] }>(`/api/v1/artists/${lp.id}`);
    expect(r.artist.name).toBe('Linkin Park');
    expect(r.albums.map((a) => a.title).toSorted()).toEqual(['Hybrid Theory', 'Meteora']);
  });

  it('álbumes paginados, con «Sin álbum» y carátula', async () => {
    const page = await get<Page<Album>>('/api/v1/albums?limit=2&offset=0');
    expect(page.total).toBe(5);
    expect(page.items).toHaveLength(2);
    const all = await get<Page<Album>>('/api/v1/albums?limit=50');
    expect(all.items.map((a) => a.title)).toContain('Sin álbum');
    const meteora = all.items.find((a) => a.title === 'Meteora')!;
    expect(meteora).toMatchObject({ artist: 'Linkin Park', trackCount: 2, year: 2003 });
    expect(meteora.coverTrackId).toBeTruthy();
  });

  it('pistas de un álbum en orden de disco y pista', async () => {
    const all = await get<Page<Album>>('/api/v1/albums?limit=50');
    const doble = all.items.find((a) => a.title === 'Doble')!;
    const r = await get<{ album: Album; tracks: Track[] }>(`/api/v1/albums/${doble.id}`);
    expect(r.tracks.map((x) => x.title)).toEqual(['Uno-nueve', 'Dos-uno']);
    const meteora = all.items.find((a) => a.title === 'Meteora')!;
    const m = await get<{ tracks: Track[] }>(`/api/v1/albums/${meteora.id}`);
    expect(m.tracks.map((x) => x.trackNo)).toEqual([7, 13]);
  });

  it('álbum inexistente da 404', async () => {
    expect((await t.request('/api/v1/albums/nada', { token })).status).toBe(404);
  });

  it('lista de pistas paginada sin las no disponibles', async () => {
    const r = await get<Page<Track>>('/api/v1/tracks?limit=100');
    expect(r.total).toBe(7);
    expect(r.items.map((x) => x.title)).not.toContain('Borrada');
  });

  it('una pista por su id (para poner a sonar lo recién descargado); las no disponibles, 404', async () => {
    const { items } = await get<Page<Track>>('/api/v1/tracks?limit=100');
    const one = items[0]!;
    expect(await get<Track>(`/api/v1/tracks/${one.id}`)).toEqual(one);
    const gone = t.db.prepare("SELECT id FROM tracks WHERE available = 0").get() as { id: string };
    expect((await t.request(`/api/v1/tracks/${gone.id}`, { token })).status).toBe(404);
  });

  it('búsqueda por prefijo y sin acentos', async () => {
    const r = await get<SearchResult>('/api/v1/search?q=guet');
    expect(r.artists.map((a) => a.name)).toEqual(['David Guetta']);
    expect(r.tracks.length).toBe(3);
    const n = await get<SearchResult>('/api/v1/search?q=nandu');
    expect(n.artists.map((a) => a.name)).toEqual(['Ñandú']);
    const empty = await get<SearchResult>(`/api/v1/search?q=${encodeURIComponent('"(*')}`);
    expect(empty).toEqual({ artists: [], albums: [], tracks: [], people: [], playlists: [] });
    const meteora = await get<SearchResult>('/api/v1/search?q=meteo');
    expect(meteora.albums.map((a) => a.title)).toEqual(['Meteora']);
  });

  it('carátula 200 en JPEG y 404 si no hay', async () => {
    const r = await get<Page<Track>>('/api/v1/tracks?limit=100');
    const numb = r.items.find((x) => x.title === 'Numb')!;
    expect(numb.hasCover).toBe(true);
    const res = await t.request(`/api/v1/tracks/${numb.id}/cover?size=200`, { token });
    expect(res.status).toBe(200);
    expect(res.headers.get('content-type')).toBe('image/jpeg');
    expect(res.headers.get('cache-control')).toBe('private, max-age=604800, immutable');
    const faint = r.items.find((x) => x.title === 'Faint')!;
    expect((await t.request(`/api/v1/tracks/${faint.id}/cover?size=200`, { token })).status).toBe(404);
  });

  it('sin sesión da 401', async () => {
    for (const p of ['/api/v1/artists', '/api/v1/albums', '/api/v1/tracks', '/api/v1/search?q=a']) {
      expect((await t.request(p)).status).toBe(401);
    }
  });
});

describe('para el inicio', () => {
  const trackId = (title: string) => (t.db.prepare('SELECT id FROM tracks WHERE title = ?').get(title) as { id: string }).id;
  const play = (userId: string | null, title: string, at: number) =>
    t.db.prepare("INSERT INTO plays (user_id, track_id, started_at, ms_played, completed, client) VALUES (?, ?, ?, 60000, 1, 'web')").run(userId, trackId(title), at);

  it('álbumes por fecha de añadido, los más nuevos primero', async () => {
    t.db.prepare("UPDATE tracks SET added_at = 9e12 WHERE album = 'Pampa'").run();
    const r = await get<Page<Album>>('/api/v1/albums?sort=recent&limit=2');
    expect(r.items[0]!.title).toBe('Pampa');
    expect(r.total).toBe(5);
    expect((await t.request('/api/v1/albums?sort=raro', { token })).status).toBe(400);
  });

  it('lo último que ha escuchado cada usuario, por álbum y sin repetir', async () => {
    const me = await t.createUser();
    const other = await t.createUser();
    play(me.id, 'Numb', 1000);
    play(me.id, 'Canción', 2000);
    play(me.id, 'Faint', 3000);
    play(other.id, 'Papercut', 4000);
    const res = await t.request('/api/v1/me/recent', { token: me.token });
    expect(res.status).toBe(200);
    const { albums } = (await res.json()) as { albums: Album[] };
    expect(albums.map((a) => a.title)).toEqual(['Meteora', 'Pampa']);
    expect((await t.request('/api/v1/me/recent')).status).toBe(401);
  });

  it('populares de un artista: las más escuchadas en casa y, si faltan, el resto', async () => {
    play(null, 'Faint', 10);
    play(null, 'Faint', 11);
    play(null, 'Faint', 12);
    play(null, 'Papercut', 13);
    const { items } = await get<{ items: Artist[] }>('/api/v1/artists');
    const lp = items.find((a) => a.name === 'Linkin Park')!;
    const { tracks } = await get<{ tracks: Track[] }>(`/api/v1/artists/${lp.id}/top`);
    // Faint: 3 + 1 del test anterior; Papercut: 1 + 1 de otro usuario; Numb: 1.
    expect(tracks.map((x) => x.title)).toEqual(['Faint', 'Papercut', 'Numb']);
    const dg = items.find((a) => a.name === 'David Guetta')!;
    expect((await get<{ tracks: Track[] }>(`/api/v1/artists/${dg.id}/top`)).tracks).toHaveLength(3);
  });
});
