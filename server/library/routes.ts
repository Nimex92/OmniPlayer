import { Hono } from 'hono';
import { readFile } from 'node:fs/promises';
import { join } from 'node:path';
import type { DatabaseSync } from 'node:sqlite';
import type { Config } from '../config.ts';
import type { AppEnv, Auth } from '../auth.ts';
import { HttpError, int } from '../http.ts';
import { NO_ALBUM, type Album, type Artist, type Track } from '../../src/api/types.ts';

const encodeKey = (k: string) => Buffer.from(k, 'utf8').toString('base64url');
const decodeKey = (id: string) => Buffer.from(id, 'base64url').toString('utf8');
const collator = new Intl.Collator('es', { sensitivity: 'base', numeric: true });

export interface TrackViewRow {
  id: string;
  title: string | null;
  artist: string | null;
  album_artist: string | null;
  album: string | null;
  track_no: number | null;
  disc_no: number | null;
  duration_ms: number | null;
  codec: string | null;
  bitrate: number | null;
  has_cover: number;
  artist_key: string;
  album_key: string;
}

export const toTrack = (r: TrackViewRow): Track => ({
  id: r.id,
  title: r.title ?? '',
  artist: r.artist ?? '',
  album: r.album ?? NO_ALBUM,
  albumId: encodeKey(r.album_key),
  artistId: encodeKey(r.artist_key),
  trackNo: r.track_no,
  discNo: r.disc_no,
  durationMs: r.duration_ms,
  codec: r.codec,
  bitrate: r.bitrate,
  hasCover: r.has_cover === 1,
});

const TRACK_COLS = 'id, title, artist, album_artist, album, track_no, disc_no, duration_ms, codec, bitrate, has_cover, artist_key, album_key';
const TRACK_ORDER = 'COALESCE(disc_no, 1), COALESCE(track_no, 9999), lower(title)';

/** Convierte lo que escribe el usuario en una consulta FTS5 segura: palabras con prefijo, todas obligatorias. */
export function ftsQuery(q: string): string | null {
  const words = q.normalize('NFC').match(/[\p{L}\p{N}]+/gu) ?? [];
  if (!words.length) return null;
  return words.slice(0, 8).map((w) => `"${w}"*`).join(' ');
}

export function libraryRoutes(db: DatabaseSync, config: Config, auth: Auth): Hono<AppEnv> {
  const r = new Hono<AppEnv>();
  r.use('/artists', auth.requireUser);
  r.use('/artists/*', auth.requireUser);
  r.use('/albums', auth.requireUser);
  r.use('/albums/*', auth.requireUser);
  r.use('/tracks', auth.requireUser);
  r.use('/tracks/*', auth.requireUser);
  r.use('/search', auth.requireUser);

  const albumRows = (where = '', ...params: string[]) =>
    db.prepare(
      `SELECT album_key, artist_key,
         MIN(album) AS album, MIN(COALESCE(album_artist, artist)) AS artist, MAX(year) AS year,
         COUNT(*) AS n, COALESCE(SUM(duration_ms), 0) AS dur, MIN(CASE WHEN has_cover = 1 THEN id END) AS cover
       FROM tracks_view WHERE available = 1 ${where} GROUP BY album_key`,
    ).all(...params) as { album_key: string; artist_key: string; album: string | null; artist: string | null; year: number | null; n: number; dur: number; cover: string | null }[];

  const toAlbum = (a: ReturnType<typeof albumRows>[number]): Album => ({
    id: encodeKey(a.album_key),
    title: a.album ?? NO_ALBUM,
    artist: a.artist ?? '',
    artistId: encodeKey(a.artist_key),
    year: a.year,
    trackCount: a.n,
    durationMs: a.dur,
    coverTrackId: a.cover,
  });
  const sortAlbums = (list: Album[]) => list.toSorted((x, y) => collator.compare(x.title, y.title) || collator.compare(x.artist, y.artist));

  const artistRows = (where = '', ...params: string[]): Artist[] =>
    (
      db.prepare(
        `SELECT artist_key, MIN(COALESCE(album_artist, artist)) AS name, COUNT(DISTINCT album_key) AS albums, COUNT(*) AS n,
           MIN(CASE WHEN has_cover = 1 THEN id END) AS cover
         FROM tracks_view WHERE available = 1 ${where} GROUP BY artist_key`,
      ).all(...params) as { artist_key: string; name: string | null; albums: number; n: number; cover: string | null }[]
    )
      .map((a) => ({ id: encodeKey(a.artist_key), name: a.name ?? '', albumCount: a.albums, trackCount: a.n, coverTrackId: a.cover }))
      .toSorted((x, y) => collator.compare(x.name, y.name));

  const paging = (c: { req: { query: (k: string) => string | undefined } }) => ({
    limit: int(c.req.query('limit') ?? '50', 'limit', { min: 1, max: 500 }),
    offset: int(c.req.query('offset') ?? '0', 'offset', { min: 0 }),
  });

  r.get('/artists', (c) => c.json({ items: artistRows() }));

  r.get('/artists/:id', (c) => {
    const key = decodeKey(c.req.param('id'));
    const artist = artistRows('AND artist_key = ?', key)[0];
    if (!artist) throw new HttpError(404, 'No existe ese artista.');
    const albums = albumRows('AND artist_key = ?', key).map(toAlbum).toSorted((x, y) => (x.year ?? 0) - (y.year ?? 0) || collator.compare(x.title, y.title));
    return c.json({ artist, albums });
  });

  r.get('/albums', (c) => {
    const { limit, offset } = paging(c);
    const all = sortAlbums(albumRows().map(toAlbum));
    return c.json({ items: all.slice(offset, offset + limit), total: all.length });
  });

  r.get('/albums/:id', (c) => {
    const key = decodeKey(c.req.param('id'));
    const row = albumRows('AND album_key = ?', key)[0];
    if (!row) throw new HttpError(404, 'No existe ese álbum.');
    const tracks = (db.prepare(`SELECT ${TRACK_COLS} FROM tracks_view WHERE available = 1 AND album_key = ? ORDER BY ${TRACK_ORDER}`).all(key) as unknown as TrackViewRow[]).map(toTrack);
    return c.json({ album: toAlbum(row), tracks });
  });

  r.get('/tracks', (c) => {
    const { limit, offset } = paging(c);
    const { n } = db.prepare('SELECT COUNT(*) AS n FROM tracks WHERE available = 1').get() as { n: number };
    const rows = db.prepare(`SELECT ${TRACK_COLS} FROM tracks_view WHERE available = 1 ORDER BY lower(title) LIMIT ? OFFSET ?`).all(limit, offset) as unknown as TrackViewRow[];
    return c.json({ items: rows.map(toTrack), total: n });
  });

  r.get('/search', (c) => {
    const q = ftsQuery(c.req.query('q') ?? '');
    if (!q) return c.json({ artists: [], albums: [], tracks: [] });
    const hits = (column: string) =>
      db.prepare(`SELECT rowid FROM tracks_fts WHERE tracks_fts MATCH ? LIMIT 500`).all(column ? `${column} : (${q})` : q).map((x) => (x as { rowid: number }).rowid);
    const inList = (ids: number[]) => (ids.length ? `AND rowid IN (${ids.join(',')})` : 'AND 0');
    const artistHits = hits('artist');
    const albumHits = hits('album');
    const artists = artistRows(inList(artistHits)).slice(0, 20);
    const albums = sortAlbums(albumRows(`${inList(albumHits)} AND album IS NOT NULL`).map(toAlbum)).slice(0, 20);
    const tracks = (db.prepare(`SELECT ${TRACK_COLS} FROM tracks_view WHERE available = 1 ${inList(hits(''))} ORDER BY lower(title) LIMIT 20`).all() as unknown as TrackViewRow[]).map(toTrack);
    return c.json({ artists, albums, tracks });
  });

  r.get('/tracks/:id/cover', async (c) => {
    const id = c.req.param('id');
    const size = c.req.query('size') === '600' ? 600 : 200;
    if (!/^[0-9a-f]{32}$/.test(id)) throw new HttpError(404, 'No hay carátula.');
    let data: Buffer;
    try {
      data = await readFile(join(config.coverDir, `${id}-${size}.jpg`));
    } catch {
      throw new HttpError(404, 'No hay carátula.');
    }
    return c.body(new Uint8Array(data), 200, { 'content-type': 'image/jpeg', 'cache-control': 'private, max-age=604800, immutable' });
  });

  return r;
}
