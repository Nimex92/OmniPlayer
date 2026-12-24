import { Hono } from 'hono';
import type { DatabaseSync } from 'node:sqlite';
import type { AppEnv, Auth } from '../auth.ts';
import { HttpError } from '../http.ts';
import { sendFileRange } from '../stream/range.ts';
import type { DiscoverArtist, ExternalTrack } from '../../src/api/types.ts';
import { ownedIndex } from '../downloads/owned.ts';
import { libraryIndex, listening } from './data.ts';
import { DeezerError, DeezerNotFound, type Deezer, type DzTrack } from './deezer.ts';
import { nameKey } from './weights.ts';

const MAX_DISCOVER = 12;
const ARTIST_SEEDS = 5;

const deezerId = (raw: string) => {
  if (!/^\d{1,12}$/.test(raw)) throw new HttpError(400, 'Id de Deezer no válido.');
  return Number(raw);
};

/** Traduce los fallos de Deezer a respuestas: no lo tiene, 404; no responde, 502. */
async function viaDeezer<T>(job: () => Promise<T>): Promise<T> {
  try {
    return await job();
  } catch (e) {
    if (e instanceof DeezerNotFound) throw new HttpError(404, 'Deezer no tiene eso.');
    if (e instanceof DeezerError) throw new HttpError(502, 'Deezer no responde ahora mismo. Prueba más tarde.');
    throw e;
  }
}

const toExternal = (t: DzTrack, owned: ReturnType<typeof ownedIndex>): ExternalTrack => ({
  deezerId: t.id,
  title: t.title,
  artist: t.artist.name,
  album: t.album.title,
  durationMs: t.duration * 1000,
  trackId: owned(t.id, t.artist.name, t.title),
});

/**
 * Música de fuera de la biblioteca (Deezer). Fotos y fragmentos pasan por aquí: el navegador nunca habla con Deezer.
 * Con Deezer apagado (DEEZER_API=off): «Descubre» y la búsqueda vacíos, y lo demás 503.
 */
export function discoverRoutes(db: DatabaseSync, auth: Auth, now: () => number, deezer: Deezer | null): Hono<AppEnv> {
  const r = new Hono<AppEnv>();
  r.use('/me/discover', auth.requireUser);
  r.use('/discover/*', auth.requireUser);

  const need = (): Deezer => {
    if (!deezer) throw new HttpError(503, 'Las recomendaciones de fuera están desactivadas.');
    return deezer;
  };
  const image = (path: string) =>
    sendFileRange(path, undefined, { 'content-type': 'image/jpeg', 'cache-control': 'private, max-age=604800' });

  /**
   * Parecidos (según Deezer) a tus 5 artistas con más peso que no están en la biblioteca, por cuántos de los tuyos
   * apuntan a ellos. Sin historial, a partir de los artistas con más canciones. Si Deezer falla, se para y da lo que tenga.
   */
  r.get('/me/discover', async (c) => {
    if (!deezer) return c.json({ artists: [] });
    const lib = libraryIndex(db);
    const { weights } = listening(db, c.get('user').id, now());
    const mine = new Map<string, { name: string; weight: number; tracks: number }>();
    for (const t of lib) {
      const a = mine.get(t.nameKey) ?? { name: t.artistName, weight: 0, tracks: 0 };
      a.weight += weights.get(t.track.id) ?? 0;
      a.tracks += 1;
      mine.set(t.nameKey, a);
    }
    // Tus artistas escuchados; si no has escuchado nada, los que más canciones tienen.
    const named = [...mine.values()].filter((a) => a.name);
    const heard = named.filter((a) => a.weight > 0);
    const seeds = (heard.length ? heard.toSorted((a, b) => b.weight - a.weight) : named.toSorted((a, b) => b.tracks - a.tracks)).slice(0, ARTIST_SEEDS);
    const found = new Map<number, DiscoverArtist & { order: number }>();
    let order = 0;
    for (const seed of seeds) {
      try {
        const id = await deezer.artistId(seed.name);
        if (!id) continue;
        for (const a of await deezer.related(id)) {
          const key = a.name ? nameKey(a.name) : '';
          if (!key || mine.has(key)) continue;
          const d = found.get(a.id) ?? { deezerId: a.id, name: a.name, because: [], order: order++ };
          if (!d.because.includes(seed.name)) d.because.push(seed.name);
          found.set(a.id, d);
        }
      } catch (e) {
        if (e instanceof DeezerError) break;
        throw e;
      }
    }
    const artists = [...found.values()]
      .toSorted((a, b) => b.because.length - a.because.length || a.order - b.order)
      .slice(0, MAX_DISCOVER)
      .map(({ order: _o, ...a }) => a);
    return c.json({ artists });
  });

  r.get('/discover/artists/:id', async (c) => {
    const id = deezerId(c.req.param('id'));
    const dz = need();
    const [artist, top] = await viaDeezer(() => Promise.all([dz.artist(id), dz.top(id)]));
    const owned = ownedIndex(db);
    return c.json({ artist: { deezerId: artist.id, name: artist.name, fans: artist.nb_fan ?? 0 }, tracks: top.map((t) => toExternal(t, owned)) });
  });

  /** Canciones de Deezer que no tienes, para el buscador (hasta 100). Lo que escribes va a Deezer (solo eso). */
  r.get('/discover/search', async (c) => {
    const q = (c.req.query('q') ?? '').trim();
    if (q.length < 2 || q.length > 100) throw new HttpError(400, 'Escribe entre 2 y 100 letras.');
    if (!deezer) return c.json({ tracks: [] });
    const found = await viaDeezer(() => deezer.searchTracks(q));
    const owned = ownedIndex(db);
    return c.json({ tracks: found.map((t) => toExternal(t, owned)).filter((t) => !t.trackId) });
  });

  r.get('/discover/artists/:id/picture', async (c) => {
    const id = deezerId(c.req.param('id'));
    const dz = need();
    const path = await viaDeezer(() =>
      dz.file(
        async () => {
          const a = await dz.artist(id);
          const url = a.picture_xl ?? a.picture_medium;
          if (!url) throw new DeezerNotFound('Sin foto');
          return url;
        },
        'jpg',
        `artist-${id}`,
      ),
    );
    return image(path);
  });

  r.get('/discover/tracks/:id/cover', async (c) => {
    const id = deezerId(c.req.param('id'));
    const dz = need();
    const path = await viaDeezer(() =>
      dz.file(
        async () => {
          const t = await dz.track(id);
          const url = t.album.cover_xl ?? t.album.cover_medium;
          if (!url) throw new DeezerNotFound('Sin portada');
          return url;
        },
        'jpg',
        `album-${id}`,
      ),
    );
    return image(path);
  });

  /** Fragmento de 30 s: el enlace de Deezer caduca, así que se pide fresco y el MP3 se guarda unos días. */
  r.get('/discover/tracks/:id/preview', async (c) => {
    const id = deezerId(c.req.param('id'));
    const dz = need();
    const path = await viaDeezer(() =>
      dz.file(
        async () => {
          const t = await dz.track(id, true);
          if (!t.preview) throw new DeezerNotFound('Sin fragmento');
          return t.preview;
        },
        'mp3',
        `preview-${id}`,
      ),
    );
    return sendFileRange(path, c.req.header('range'), { 'content-type': 'audio/mpeg', 'cache-control': 'private, max-age=86400' });
  });

  return r;
}
