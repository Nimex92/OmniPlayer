import { createHash } from 'node:crypto';
import { mkdirSync } from 'node:fs';
import { rename, stat, writeFile } from 'node:fs/promises';
import { join } from 'node:path';
import type { DatabaseSync } from 'node:sqlite';
import { nameKey } from './weights.ts';
import type { SimilarArtists } from './routes.ts';

/**
 * Cliente de la API pública de Deezer (sin clave) para «artistas parecidos» y la música de fuera de la biblioteca.
 * Solo se le envían nombres de artistas e ids de Deezer. Peticiones de una en una, con pausa (el límite es ~50 cada 5 s),
 * 5 s como mucho cada una y respuestas guardadas 7 días en SQLite. Los fallos no se guardan.
 */

export interface DzArtist {
  id: number;
  name: string;
  nb_fan?: number;
  picture_medium?: string;
  picture_xl?: string;
}
export interface DzTrack {
  id: number;
  title: string;
  duration: number;
  preview: string;
  artist: { id: number; name: string };
  album: { id?: number; title: string; cover_medium?: string; cover_xl?: string };
  /** Solo en /track/:id. */
  track_position?: number;
  disk_number?: number;
  release_date?: string;
}

export interface Deezer extends SimilarArtists {
  artistId(name: string): Promise<number | null>;
  artist(id: number): Promise<DzArtist>;
  related(id: number): Promise<DzArtist[]>;
  top(id: number): Promise<DzTrack[]>;
  /** Siempre fresca: el enlace del fragmento caduca. */
  track(id: number, fresh?: boolean): Promise<DzTrack>;
  /** Buscar canciones (sin caché: cada búsqueda es distinta). */
  searchTracks(q: string): Promise<DzTrack[]>;
  /**
   * Descarga (o reutiliza) un archivo de Deezer y devuelve su ruta en disco. `url` puede ser una función: así solo se
   * pide (por ejemplo, el enlace fresco de un fragmento) si el archivo no está ya guardado; entonces `key` es obligatoria.
   */
  file(url: string | (() => Promise<string>), ext: string, key?: string): Promise<string>;
  /** Busca en segundo plano los ids y parecidos que falten, para que luego no haya que esperar. */
  warmUp(names: string[]): Promise<void>;
}

export interface DeezerOptions {
  base: string;
  /** Carpeta para fotos y fragmentos. */
  dir: string;
  fetch?: typeof fetch;
  now?: () => number;
  delayMs?: number;
  timeoutMs?: number;
}

const DAY = 86_400_000;
const TTL = 7 * DAY;
/** Un artista no encontrado se vuelve a buscar al mes (puede aparecer en Deezer). */
const MISS_TTL = 30 * DAY;

export class DeezerError extends Error {}
/** Deezer responde, pero no tiene ese artista o canción. */
export class DeezerNotFound extends DeezerError {}

export function makeDeezer(db: DatabaseSync, opts: DeezerOptions): Deezer {
  const base = opts.base.replace(/\/+$/, '');
  const baseHost = new URL(base).host;
  const doFetch = opts.fetch ?? fetch;
  const now = opts.now ?? Date.now;
  const delayMs = opts.delayMs ?? 120;
  const timeoutMs = opts.timeoutMs ?? 5000;
  mkdirSync(opts.dir, { recursive: true });

  // Cola: una petición cada vez, con una pausa entre ellas.
  let queue: Promise<unknown> = Promise.resolve();
  const serial = <T>(job: () => Promise<T>): Promise<T> => {
    const run = queue.then(async () => {
      try {
        return await job();
      } finally {
        if (delayMs) await new Promise((r) => setTimeout(r, delayMs));
      }
    });
    queue = run.catch(() => undefined);
    return run;
  };

  const request = (url: string) =>
    serial(async () => {
      let res: Response;
      try {
        res = await doFetch(url, { signal: AbortSignal.timeout(timeoutMs), headers: { accept: 'application/json' } });
      } catch (e) {
        throw new DeezerError(`Deezer no responde: ${(e as Error).message}`);
      }
      if (!res.ok) throw new DeezerError(`Deezer respondió ${res.status}`);
      const body = (await res.json()) as { error?: unknown };
      if (body && typeof body === 'object' && 'error' in body) throw new DeezerNotFound('Deezer no tiene ese dato');
      return body;
    });

  const cached = (key: string, ttl = TTL) => {
    const row = db.prepare('SELECT body, fetched_at FROM deezer_cache WHERE key = ?').get(key) as { body: string; fetched_at: number } | undefined;
    return row && now() - row.fetched_at < ttl ? (JSON.parse(row.body) as unknown) : undefined;
  };
  const get = async <T>(path: string, fresh = false): Promise<T> => {
    const hit = fresh ? undefined : cached(path);
    if (hit !== undefined) return hit as T;
    const body = await request(base + path);
    db.prepare('INSERT INTO deezer_cache (key, body, fetched_at) VALUES (?, ?, ?) ON CONFLICT(key) DO UPDATE SET body = excluded.body, fetched_at = excluded.fetched_at').run(
      path,
      JSON.stringify(body),
      now(),
    );
    return body as T;
  };

  const relatedPath = (id: number) => `/artist/${id}/related?limit=20`;

  const self: Deezer = {
    async artistId(name) {
      const key = nameKey(name);
      if (!key) return null;
      const row = db.prepare('SELECT deezer_id, checked_at FROM deezer_artists WHERE name_key = ?').get(key) as { deezer_id: number | null; checked_at: number } | undefined;
      if (row && (row.deezer_id !== null ? now() - row.checked_at < TTL * 8 : now() - row.checked_at < MISS_TTL)) return row.deezer_id;
      const { data } = await get<{ data: DzArtist[] }>(`/search/artist?q=${encodeURIComponent(name)}&limit=10`);
      const match = data.find((a) => nameKey(a.name) === key) ?? null;
      db.prepare('INSERT INTO deezer_artists (name_key, deezer_id, checked_at) VALUES (?, ?, ?) ON CONFLICT(name_key) DO UPDATE SET deezer_id = excluded.deezer_id, checked_at = excluded.checked_at').run(
        key,
        match?.id ?? null,
        now(),
      );
      return match?.id ?? null;
    },
    artist: (id) => get<DzArtist>(`/artist/${id}`),
    related: async (id) => (await get<{ data: DzArtist[] }>(relatedPath(id))).data,
    top: async (id) => (await get<{ data: DzTrack[] }>(`/artist/${id}/top?limit=10`)).data,
    track: (id, fresh = false) => get<DzTrack>(`/track/${id}`, fresh),
    searchTracks: async (q) => ((await request(`${base}/search/track?q=${encodeURIComponent(q)}&limit=100`)) as { data: DzTrack[] }).data,

    relatedKeys(key) {
      const row = db.prepare('SELECT deezer_id FROM deezer_artists WHERE name_key = ?').get(key) as { deezer_id: number | null } | undefined;
      if (!row?.deezer_id) return [];
      // Aunque esté caducado, sirve: es mejor un parecido de hace unos días que ninguno.
      const hit = cached(relatedPath(row.deezer_id), Infinity) as { data: DzArtist[] } | undefined;
      return hit ? hit.data.map((a) => nameKey(a.name)) : [];
    },

    async file(source, ext, key) {
      if (typeof source !== 'string' && !key) throw new Error('file(): con una función hace falta key.');
      const name = (key ?? createHash('sha1').update(source as string).digest('hex')).replace(/[^\w-]/g, '_');
      const path = join(opts.dir, `${name}.${ext}`);
      const st = await stat(path).catch(() => null);
      if (st && now() - st.mtimeMs < TTL) return path;
      const url = typeof source === 'string' ? source : await source();
      const u = new URL(url);
      const allowed = (u.protocol === 'https:' || u.protocol === 'http:') && (u.host === baseHost || u.hostname.endsWith('.dzcdn.net'));
      if (!allowed) throw new DeezerError('Ese archivo no es de Deezer.');
      const bytes = await serial(async () => {
        const res = await doFetch(url, { signal: AbortSignal.timeout(timeoutMs * 2) }).catch((e: Error) => {
          throw new DeezerError(`Deezer no responde: ${e.message}`);
        });
        if (!res.ok) throw new DeezerError(`Deezer respondió ${res.status}`);
        return Buffer.from(await res.arrayBuffer());
      });
      const tmp = `${path}.${process.pid}.tmp`;
      await writeFile(tmp, bytes);
      await rename(tmp, path);
      return path;
    },

    async warmUp(names) {
      let failures = 0;
      for (const name of names) {
        try {
          const id = await self.artistId(name);
          if (id) await self.related(id);
          failures = 0;
        } catch {
          // Deezer caído: tras unos cuantos fallos seguidos, se deja para la próxima vez.
          if (++failures >= 3) return;
        }
      }
    },
  };
  return self;
}
