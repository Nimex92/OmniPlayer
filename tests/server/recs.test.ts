import { beforeAll, describe, expect, it } from 'vitest';
import type { Album, Artist, Track } from '../../src/api/types.ts';
import { scanLibrary } from '../../server/scanner/scan.ts';
import { madridDate } from '../../server/recs/weights.ts';
import { makeAudio } from '../fixtures/make-audio.ts';
import { makeTestApp, tmpDir } from './helpers.ts';

const DAY = 86_400_000;
let clock = Date.UTC(2026, 11, 24, 12);
let t: ReturnType<typeof makeTestApp>;
let me: { id: string; token: string };
let fresh: { id: string; token: string };
const id = {} as Record<string, string>;

const call = async <T = unknown>(token: string, path: string, init: { method?: string; json?: unknown } = {}, status = 200): Promise<T> => {
  const res = await t.request(`/api/v1${path}`, { token, ...init });
  expect(res.status, `${init.method ?? 'GET'} ${path}`).toBe(status);
  return (res.status === 204 ? undefined : await res.json()) as T;
};

/** Escuchas de `user` a `title`, hace `daysAgo` días; `full`: completas (si no, 10 s, que no cuentan). */
const play = (user: string, title: string, times: number, daysAgo = 1, full = true) => {
  for (let i = 0; i < times; i++) {
    t.db
      .prepare('INSERT INTO plays (user_id, track_id, started_at, ms_played, completed, client) VALUES (?, ?, ?, ?, ?, ?)')
      .run(user, id[title]!, clock - daysAgo * DAY - i * 60_000, full ? 200_000 : 10_000, full ? 1 : 0, 'web');
  }
};

const LIBRARY: [string, string, string, string, string][] = [
  // título, artista, álbum, género, año
  ['Papercut', 'Linkin Park', 'Hybrid Theory', 'Alternative-Rock', '2000'],
  ['Crawling', 'Linkin Park', 'Hybrid Theory', 'Alternative-Rock', '2000'],
  ['Numb', 'Linkin Park', 'Meteora', 'Rock', '2003'],
  ['Faint', 'Linkin Park', 'Meteora', 'Rock', '2003'],
  ['Last Resort', 'Papa Roach', 'Infest', 'Rock', '2000'],
  ['Between Angels', 'Papa Roach', 'Infest', 'Rock', '2000'],
  ['Lose Yourself', 'Eminem', '8 Mile', 'Rap', '2002'],
  ['Stan', 'Eminem', 'Marshall', 'Rap/Hip-Hop', '2000'],
  ['Mitad y mitad', 'Kase.O', 'El círculo', 'Rap/Hip Hop', '2016'],
  ['Titanium', 'David Guetta', 'Nothing But the Beat', 'Dance, Club, Pop', '2011'],
  ['Sin género', 'Nadie', 'Nada', '', '1990'],
];

beforeAll(async () => {
  const music = tmpDir();
  let f = 300;
  for (const [i, [title, artist, album, genre, date]] of LIBRARY.entries()) {
    makeAudio(music, `${artist}/${i}.flac`, { freq: (f += 37), seconds: 1, tags: { title, artist, album, genre, date, track: String(i + 1) } });
  }
  t = makeTestApp({ musicDir: music, now: () => clock });
  await scanLibrary(t.db, t.config);
  for (const r of t.db.prepare('SELECT id, title FROM tracks').all() as { id: string; title: string }[]) id[r.title] = r.id;
  me = await t.createUser();
  fresh = await t.createUser();
  play(me.id, 'Papercut', 3);
  play(me.id, 'Numb', 1, 5);
  play(me.id, 'Lose Yourself', 4, 2, false); // escuchas cortas: no cuentan
  play(me.id, 'Last Resort', 6, 100); // mucho, pero hace más de tres meses
});

describe('lo más escuchado', () => {
  it('canciones: los últimos 30 días o siempre; las escuchas cortas no cuentan', async () => {
    const recent = await call<{ tracks: Track[] }>(me.token, '/me/top/tracks?range=30d');
    expect(recent.tracks.map((x) => x.title)).toEqual(['Papercut', 'Numb']);
    const all = await call<{ tracks: Track[] }>(me.token, '/me/top/tracks?range=all&limit=2');
    expect(all.tracks.map((x) => x.title)).toEqual(['Last Resort', 'Papercut']);
  });

  it('artistas, con su número de escuchas', async () => {
    const { artists } = await call<{ artists: (Artist & { plays: number })[] }>(me.token, '/me/top/artists?range=all');
    expect(artists.map((a) => [a.name, a.plays])).toEqual([
      ['Papa Roach', 6],
      ['Linkin Park', 4],
    ]);
  });

  it('cada cual lo suyo; un rango raro da 400', async () => {
    expect((await call<{ tracks: Track[] }>(fresh.token, '/me/top/tracks')).tracks).toEqual([]);
    await call(me.token, '/me/top/tracks?range=semana', {}, 400);
  });
});

describe('tu mix del día', () => {
  it('el mismo todo el día, sin repetir canciones y con lo tuyo dentro', async () => {
    const a = await call<{ tracks: Track[]; generatedFor: string }>(me.token, '/me/mix');
    const b = await call<{ tracks: Track[]; generatedFor: string }>(me.token, '/me/mix');
    expect(a.generatedFor).toBe(madridDate(clock));
    expect(b.tracks.map((x) => x.id)).toEqual(a.tracks.map((x) => x.id));
    expect(new Set(a.tracks.map((x) => x.id)).size).toBe(a.tracks.length);
    expect(a.tracks.length).toBeGreaterThanOrEqual(6);
    expect(a.tracks.length).toBeLessThanOrEqual(50);
    expect(a.tracks.map((x) => x.title)).toContain('Papercut');
  });

  it('lo parecido a lo tuyo va antes que lo que no se parece', async () => {
    const { tracks } = await call<{ tracks: Track[] }>(me.token, '/me/mix');
    const titles = tracks.map((x) => x.title);
    // Rock (lo que escucho) presente; lo de otros géneros, si sale, después de todo el rock.
    expect(titles).toContain('Last Resort');
    const lastRock = Math.max(...['Papercut', 'Crawling', 'Numb', 'Faint', 'Last Resort', 'Between Angels'].map((x) => titles.indexOf(x)));
    const firstOther = Math.min(...['Titanium', 'Mitad y mitad', 'Sin género'].map((x) => titles.indexOf(x)).filter((i) => i >= 0), Infinity);
    expect(lastRock).toBeLessThan(firstOther);
  });

  it('otro día, otro mix', async () => {
    const today = (await call<{ tracks: Track[] }>(me.token, '/me/mix')).tracks.map((x) => x.id).join();
    clock += DAY;
    const tomorrow = await call<{ tracks: Track[]; generatedFor: string }>(me.token, '/me/mix');
    clock -= DAY;
    expect(tomorrow.generatedFor).not.toBe(madridDate(clock));
    expect(tomorrow.tracks.map((x) => x.id).join()).not.toBe(today);
  });

  it('sin historial sale de tus me gusta; sin me gusta, de lo último añadido', async () => {
    const empty = await call<{ tracks: Track[] }>(fresh.token, '/me/mix');
    expect(empty.tracks.length).toBeGreaterThan(0);
    await call(fresh.token, `/me/likes/${id['Stan']}`, { method: 'PUT' }, 204);
    const liked = await call<{ tracks: Track[] }>(fresh.token, '/me/mix');
    expect(liked.tracks[0]!.title).toBe('Stan');
    await call(fresh.token, `/me/likes/${id['Stan']}`, { method: 'DELETE' }, 204);
  });
});

describe('recomendaciones de tu biblioteca', () => {
  it('«porque escuchas X» con artistas parecidos que no has escuchado este mes', async () => {
    const r = await call<{ becauseYouListen: { artist: Artist; artists: Artist[] }[]; rediscover: Album[] }>(me.token, '/me/recommendations');
    const first = r.becauseYouListen[0]!;
    expect(first.artist.name).toBe('Linkin Park');
    expect(first.artists.map((a) => a.name)).toEqual(['Papa Roach']);
  });

  it('«redescubre»: lo que no suena hace más de tres meses primero, luego lo nunca escuchado', async () => {
    const { rediscover } = await call<{ rediscover: Album[] }>(me.token, '/me/recommendations');
    expect(rediscover[0]!.title).toBe('Infest');
    expect(rediscover.map((a) => a.title)).not.toContain('Hybrid Theory');
    expect(rediscover.length).toBeGreaterThan(1);
  });

  it('sin historial no falla', async () => {
    const r = await call<{ becauseYouListen: unknown[]; rediscover: Album[] }>(fresh.token, '/me/recommendations');
    expect(r.becauseYouListen).toEqual([]);
    expect(r.rediscover.length).toBeGreaterThan(0);
  });
});

describe('radio', () => {
  it('empieza por la canción y sigue con lo parecido antes que lo demás', async () => {
    const { tracks } = await call<{ tracks: Track[] }>(me.token, `/tracks/${id['Papercut']}/radio`);
    const titles = tracks.map((x) => x.title);
    expect(titles[0]).toBe('Papercut');
    expect(new Set(titles).size).toBe(titles.length);
    const rock = ['Crawling', 'Numb', 'Faint', 'Last Resort', 'Between Angels'];
    for (const x of rock) expect(titles).toContain(x);
    const lastRock = Math.max(...rock.map((x) => titles.indexOf(x)));
    const others = titles.filter((x) => !rock.includes(x) && x !== 'Papercut').map((x) => titles.indexOf(x));
    for (const i of others) expect(i).toBeGreaterThan(lastRock);
  });

  it('una canción que no existe da 404', async () => {
    await call(me.token, '/tracks/0123456789abcdef0123456789abcdef/radio', {}, 404);
  });
});
