import { Hono } from 'hono';
import type { DatabaseSync } from 'node:sqlite';
import type { AppEnv, Auth } from '../auth.ts';
import { HttpError, int } from '../http.ts';
import { albumRowsOf, artistRowsOf, toAlbum } from '../library/routes.ts';
import type { Album, Artist, Track } from '../../src/api/types.ts';
import { libraryIndex, likedIds, listening, type LibTrack } from './data.ts';
import { madridDate, seeded, spreadArtists, weightedSample } from './weights.ts';

const DAY = 86_400_000;
const MIX_SIZE = 50;
const RADIO_SIZE = 50;
const RADIO_MIN = 20;

/** Artistas parecidos según fuera (Deezer), por clave de nombre. Solo lee lo que ya está en caché: nunca espera. */
export interface SimilarArtists {
  relatedKeys(nameKey: string): string[];
}
const NO_SIMILAR: SimilarArtists = { relatedKeys: () => [] };

/** Mezcla con semilla (Fisher–Yates). */
function shuffle<T>(items: T[], rnd: () => number): T[] {
  const a = [...items];
  for (let i = a.length - 1; i > 0; i--) {
    const j = Math.floor(rnd() * (i + 1));
    [a[i], a[j]] = [a[j]!, a[i]!];
  }
  return a;
}

/** Deja `first` delante y reparte el resto sin el mismo artista seguido (tampoco justo detrás de `first`). */
function arrange(first: LibTrack | undefined, rest: LibTrack[]): LibTrack[] {
  const spread = spreadArtists(rest, (t) => t.artistKey);
  if (!first) return spread;
  const j = spread.findIndex((t) => t.artistKey !== first.artistKey);
  if (j > 0) spread.unshift(...spread.splice(j, 1));
  return [first, ...spread];
}

/** Lo que escucha alguien, resumido: peso por artista y por familia de género. */
function profile(lib: LibTrack[], weights: Map<string, number>) {
  const artists = new Map<string, number>();
  const families = new Map<string, number>();
  for (const t of lib) {
    const w = weights.get(t.track.id);
    if (!w) continue;
    artists.set(t.nameKey, (artists.get(t.nameKey) ?? 0) + w);
    for (const f of t.families) families.set(f, (families.get(f) ?? 0) + w);
  }
  return { artists, families };
}

export function recsRoutes(db: DatabaseSync, auth: Auth, now: () => number, similar: SimilarArtists = NO_SIMILAR): Hono<AppEnv> {
  const r = new Hono<AppEnv>();
  r.use('/me/top/*', auth.requireUser);
  r.use('/me/mix', auth.requireUser);
  r.use('/me/recommendations', auth.requireUser);
  r.use('/tracks/:id/radio', auth.requireUser);

  const rangeSince = (range: string | undefined) => {
    if (range === undefined || range === '30d') return now() - 30 * DAY;
    if (range === 'all') return 0;
    throw new HttpError(400, 'Rango no válido: 30d o all.');
  };

  r.get('/me/top/tracks', (c) => {
    const since = rangeSince(c.req.query('range'));
    const limit = int(c.req.query('limit') ?? '20', 'limit', { min: 1, max: 100 });
    const { counts, lastPlayed } = listening(db, c.get('user').id, now(), since);
    const byId = new Map(libraryIndex(db).map((t) => [t.track.id, t.track]));
    const tracks = [...counts.keys()]
      .filter((id) => byId.has(id))
      .toSorted((a, b) => counts.get(b)! - counts.get(a)! || lastPlayed.get(b)! - lastPlayed.get(a)!)
      .slice(0, limit)
      .map((id) => byId.get(id)!);
    return c.json({ tracks });
  });

  r.get('/me/top/artists', (c) => {
    const since = rangeSince(c.req.query('range'));
    const limit = int(c.req.query('limit') ?? '10', 'limit', { min: 1, max: 50 });
    const { counts } = listening(db, c.get('user').id, now(), since);
    const plays = new Map<string, number>();
    for (const t of libraryIndex(db)) {
      const n = counts.get(t.track.id);
      if (n) plays.set(t.track.artistId, (plays.get(t.track.artistId) ?? 0) + n);
    }
    const artists = artistRowsOf(db)
      .filter((a) => plays.has(a.id))
      .map((a) => ({ ...a, plays: plays.get(a.id)! }))
      .toSorted((a, b) => b.plays - a.plays)
      .slice(0, limit);
    return c.json({ artists });
  });

  /**
   * Tu mix del día: ~40 % de lo tuyo (sorteo por peso) y ~60 % de lo parecido que no ha sonado en 14 días
   * (mismos artistas, artistas parecidos, mismas familias de género). Sin historial, de tus me gusta o de lo último
   * añadido. Mismo usuario y mismo día, mismo mix. Si la biblioteca no da para 50, se completa con el resto, al final.
   */
  r.get('/me/mix', (c) => {
    const user = c.get('user');
    const today = madridDate(now());
    const rnd = seeded(`${user.id}|${today}`);
    const lib = libraryIndex(db);
    const byId = new Map(lib.map((t) => [t.track.id, t]));
    const { weights, lastPlayed } = listening(db, user.id, now());

    let seeds = new Map([...weights].filter(([id]) => byId.has(id)));
    if (!seeds.size) {
      const liked = likedIds(db, user.id).filter((id) => byId.has(id));
      // Los me gusta: el último vale un poco más.
      seeds = new Map(liked.map((id, i) => [id, 1 / (1 + i * 0.05)]));
    }
    if (!seeds.size) {
      seeds = new Map(lib.toSorted((a, b) => b.addedAt - a.addedAt).slice(0, 20).map((t, i) => [t.track.id, 1 / (1 + i * 0.05)]));
    }

    const seedTracks = [...seeds.keys()].map((id) => byId.get(id)!);
    const core = weightedSample(seedTracks, (t) => seeds.get(t.track.id)!, Math.round(MIX_SIZE * 0.4), rnd);
    const first = core.toSorted((a, b) => seeds.get(b.track.id)! - seeds.get(a.track.id)!)[0];

    const { artists, families } = profile(lib, seeds);
    const relatedKeys = new Set([...artists.keys()].flatMap((k) => similar.relatedKeys(k)));
    const famTotal = [...families.values()].reduce((a, b) => a + b, 0) || 1;
    const artTotal = [...artists.values()].reduce((a, b) => a + b, 0) || 1;
    const taken = new Set(core.map((t) => t.track.id));
    const recent = now() - 14 * DAY;
    const score = (t: LibTrack) =>
      (artists.get(t.nameKey) ?? 0) / artTotal +
      (relatedKeys.has(t.nameKey) ? 0.5 : 0) +
      t.families.reduce((s, f) => s + (families.get(f) ?? 0) / famTotal, 0);
    const candidates = lib.filter((t) => !taken.has(t.track.id) && (lastPlayed.get(t.track.id) ?? 0) < recent && score(t) > 0);
    const similarPart = weightedSample(candidates, score, MIX_SIZE - core.length, rnd);
    for (const t of similarPart) taken.add(t.track.id);

    const main = arrange(first, shuffle(core.concat(similarPart).filter((t) => t !== first), rnd));
    const filler = spreadArtists(shuffle(lib.filter((t) => !taken.has(t.track.id)), rnd), (t) => t.artistKey).slice(0, MIX_SIZE - main.length);
    return c.json({ tracks: [...main, ...filler].map((t) => t.track), generatedFor: today });
  });

  /**
   * «Porque escuchas X» (X: tus 3 artistas con más peso; parecidos de Deezer en tu biblioteca y artistas de sus mismas
   * familias que no has escuchado en 30 días) y «Redescubre» (álbumes que no suenan hace más de 90 días, y si faltan,
   * nunca escuchados, sorteados cada día).
   */
  r.get('/me/recommendations', (c) => {
    const user = c.get('user');
    const lib = libraryIndex(db);
    const { weights, lastPlayed } = listening(db, user.id, now());
    const { artists: artistWeight } = profile(lib, weights);
    const allArtists = artistRowsOf(db);
    const artistById = new Map(allArtists.map((a) => [a.id, a]));

    // Por artista: su id público, su clave de nombre, sus familias y cuándo lo escuchaste por última vez.
    const info = new Map<string, { id: string; families: Set<string>; last: number }>();
    for (const t of lib) {
      const i = info.get(t.nameKey) ?? { id: t.track.artistId, families: new Set<string>(), last: 0 };
      t.families.forEach((f) => i.families.add(f));
      i.last = Math.max(i.last, lastPlayed.get(t.track.id) ?? 0);
      info.set(t.nameKey, i);
    }
    const monthAgo = now() - 30 * DAY;
    const becauseYouListen: { artist: Artist; artists: Artist[] }[] = [];
    for (const [key] of [...artistWeight].toSorted((a, b) => b[1] - a[1]).slice(0, 3)) {
      const me = info.get(key);
      const artist = me && artistById.get(me.id);
      if (!me || !artist) continue;
      const fromDeezer = similar.relatedKeys(key).filter((k) => info.has(k));
      const byGenre = [...info]
        .filter(([k, i]) => k !== key && [...i.families].some((f) => me.families.has(f)))
        .map(([k, i]) => ({ k, shared: [...i.families].filter((f) => me.families.has(f)).length }))
        .toSorted((a, b) => b.shared - a.shared)
        .map((x) => x.k);
      const keys = [...new Set([...fromDeezer, ...byGenre])].filter((k) => k !== key && info.get(k)!.last < monthAgo).slice(0, 8);
      const artists = keys.map((k) => artistById.get(info.get(k)!.id)).filter((a): a is Artist => !!a);
      if (artists.length) becauseYouListen.push({ artist, artists });
    }

    const lastByAlbum = new Map<string, number>();
    const playsByAlbum = new Map<string, number>();
    for (const t of lib) {
      const last = lastPlayed.get(t.track.id);
      if (!last) continue;
      lastByAlbum.set(t.albumKey, Math.max(lastByAlbum.get(t.albumKey) ?? 0, last));
      playsByAlbum.set(t.albumKey, (playsByAlbum.get(t.albumKey) ?? 0) + 1);
    }
    const albumRows = albumRowsOf(db);
    const old = now() - 90 * DAY;
    const forgotten = albumRows
      .filter((a) => lastByAlbum.has(a.album_key) && lastByAlbum.get(a.album_key)! < old)
      .toSorted((a, b) => playsByAlbum.get(b.album_key)! - playsByAlbum.get(a.album_key)!);
    const never = shuffle(
      albumRows.filter((a) => !lastByAlbum.has(a.album_key)),
      seeded(`${user.id}|${madridDate(now())}|redescubre`),
    );
    const rediscover: Album[] = [...forgotten, ...never].slice(0, 12).map(toAlbum);
    return c.json({ becauseYouListen, rediscover });
  });

  /**
   * Radio de una canción: ella primero; luego, por sorteo con peso, su artista (5 como mucho), artistas parecidos
   * y canciones de sus familias de género (más si el año es cercano). Si no llega a 20, se completa con el resto.
   */
  r.get('/tracks/:id/radio', (c) => {
    const lib = libraryIndex(db);
    const seed = lib.find((t) => t.track.id === c.req.param('id'));
    if (!seed) throw new HttpError(404, 'No existe esa canción.');
    const rnd = seeded(`${seed.track.id}|${now()}`);
    const related = new Set(similar.relatedKeys(seed.nameKey));
    const score = (t: LibTrack) => {
      let s = 0;
      if (t.nameKey === seed.nameKey) s += 3;
      if (related.has(t.nameKey)) s += 2;
      const shared = t.families.filter((f) => seed.families.includes(f)).length;
      if (shared) s += shared + (t.year && seed.year && Math.abs(t.year - seed.year) <= 5 ? 0.5 : 0);
      return s;
    };
    const others = lib.filter((t) => t !== seed);
    const sameArtist = weightedSample(others.filter((t) => t.nameKey === seed.nameKey), score, 5, rnd);
    const rest = others.filter((t) => t.nameKey !== seed.nameKey && score(t) > 0);
    const picked = [...sameArtist, ...weightedSample(rest, score, RADIO_SIZE - 1 - sameArtist.length, rnd)];
    const taken = new Set([seed, ...picked]);
    const main = arrange(seed, shuffle(picked, rnd));
    const filler = shuffle(others.filter((t) => !taken.has(t)), rnd).slice(0, Math.max(0, RADIO_MIN - main.length));
    return c.json({ tracks: [...main, ...filler].map((t) => t.track) as Track[] });
  });

  return r;
}
