import { execFileSync } from 'node:child_process';
import { readFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';

/**
 * Deezer falso para las pruebas: responde como la API pública a las rutas que usa OmniPlayer. `base` es su propia
 * dirección (las fotos y fragmentos apuntan a ella). Linkin Park y Sum 41 están en la biblioteca de prueba;
 * Evanescence y The Offspring no.
 */
const ARTISTS: Record<number, { name: string; fans: number; related: number[] }> = {
  92: { name: 'Linkin Park', fans: 12_000_000, related: [93, 94, 95, 96] },
  93: { name: 'Sum 41', fans: 2_000_000, related: [92, 96] },
  94: { name: 'Evanescence', fans: 5_000_000, related: [92] },
  95: { name: 'Papa Roach', fans: 3_000_000, related: [92] },
  96: { name: 'The Offspring', fans: 4_000_000, related: [93, 92] },
};
const TRACKS: Record<number, { title: string; album: string; artist: number; duration: number }> = {
  9401: { title: 'Bring Me to Life', album: 'Fallen', artist: 94, duration: 236 },
  9402: { title: 'Going Under', album: 'Fallen', artist: 94, duration: 214 },
  9501: { title: 'Last Resort', album: 'Infest', artist: 95, duration: 199 },
  9601: { title: 'Self Esteem', album: 'Smash', artist: 96, duration: 257 },
  9602: { title: 'The Kids Aren’t Alright', album: 'Americana', artist: 96, duration: 180 },
};

let mp3: Buffer | null = null;
/** Un MP3 de verdad (1 s de tono), para que el navegador pueda reproducir el «fragmento». */
export function previewBytes(): Buffer {
  if (!mp3) {
    const out = join(tmpdir(), `omniplayer-preview-${process.pid}.mp3`);
    execFileSync('ffmpeg', ['-v', 'error', '-y', '-f', 'lavfi', '-i', 'sine=frequency=660:duration=1', '-b:a', '64k', out]);
    mp3 = readFileSync(out);
  }
  return mp3;
}
const JPEG = Buffer.from('ffd8ffe000104a46494600010100000100010000ffd9', 'hex');

export interface FakeDeezer {
  fetch: typeof fetch;
  /** Rutas pedidas, en orden. */
  calls: string[];
  /** Si es true, todo responde 500 (Deezer caído). */
  down: boolean;
}

export function fakeDeezer(base = 'http://deezer.test'): FakeDeezer {
  const artistJson = (id: number) => ({
    id,
    name: ARTISTS[id]!.name,
    nb_fan: ARTISTS[id]!.fans,
    picture_medium: `${base}/img/artist-${id}.jpg`,
    picture_xl: `${base}/img/artist-${id}.jpg`,
    type: 'artist',
  });
  const trackJson = (id: number) => {
    const t = TRACKS[id]!;
    return {
      id,
      title: t.title,
      duration: t.duration,
      preview: `${base}/preview/${id}.mp3?hdnea=exp=1`,
      artist: { id: t.artist, name: ARTISTS[t.artist]!.name },
      track_position: id % 100,
      disk_number: 1,
      release_date: '2003-03-04',
      album: { id: id - (id % 100), title: t.album, cover_medium: `${base}/img/album-${id}.jpg`, cover_xl: `${base}/img/album-${id}.jpg` },
    };
  };
  const route = (path: string, q: URLSearchParams): unknown => {
    let m: RegExpExecArray | null;
    if (path === '/search/artist') {
      const want = (q.get('q') ?? '').toLowerCase();
      return { data: Object.keys(ARTISTS).map(Number).filter((id) => ARTISTS[id]!.name.toLowerCase().includes(want)).map(artistJson) };
    }
    if (path === '/search/track') {
      const want = (q.get('q') ?? '').toLowerCase();
      // Como Deezer: 25 si no se dice otra cosa.
      const limit = Number(q.get('limit') ?? 25);
      // «relleno»: 150 canciones de mentira, para ver que se pide y se enseña más de una página.
      if (want === 'relleno') {
        const fill = Array.from({ length: 150 }, (_, i) => ({
          id: 80000 + i,
          title: `Relleno ${i + 1}`,
          duration: 200,
          preview: `${base}/preview/${80000 + i}.mp3?hdnea=exp=1`,
          artist: { id: 990, name: 'Banda Relleno' },
          album: { id: 80000, title: 'Relleno', cover_medium: `${base}/img/album-80000.jpg` },
        }));
        return { data: fill.slice(0, limit) };
      }
      return {
        data: Object.keys(TRACKS)
          .map(Number)
          .filter((id) => `${TRACKS[id]!.title} ${ARTISTS[TRACKS[id]!.artist]!.name}`.toLowerCase().includes(want))
          .map(trackJson)
          .slice(0, limit),
      };
    }
    if ((m = /^\/artist\/(\d+)\/related$/.exec(path))) return { data: (ARTISTS[+m[1]!]?.related ?? []).map(artistJson) };
    if ((m = /^\/artist\/(\d+)\/top$/.exec(path)))
      return { data: Object.keys(TRACKS).map(Number).filter((id) => TRACKS[id]!.artist === +m![1]!).map(trackJson) };
    if ((m = /^\/artist\/(\d+)$/.exec(path))) return ARTISTS[+m[1]!] ? artistJson(+m[1]!) : { error: { type: 'DataException', message: 'no data', code: 800 } };
    if ((m = /^\/track\/(\d+)$/.exec(path))) return TRACKS[+m[1]!] ? trackJson(+m[1]!) : { error: { type: 'DataException', message: 'no data', code: 800 } };
    return undefined;
  };

  const self: FakeDeezer = {
    calls: [],
    down: false,
    fetch: async (input) => {
      const url = new URL(input instanceof Request ? input.url : String(input));
      self.calls.push(url.pathname + url.search);
      if (self.down) return new Response('caído', { status: 500 });
      if (url.pathname.startsWith('/preview/')) return new Response(new Uint8Array(previewBytes()), { headers: { 'content-type': 'audio/mpeg' } });
      if (url.pathname.startsWith('/img/')) return new Response(new Uint8Array(JPEG), { headers: { 'content-type': 'image/jpeg' } });
      const body = route(url.pathname, url.searchParams);
      return body === undefined ? new Response('no', { status: 404 }) : Response.json(body);
    },
  };
  return self;
}
