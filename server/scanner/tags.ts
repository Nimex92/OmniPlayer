import { parseFile } from 'music-metadata';
import { basename, dirname, extname } from 'node:path';

export interface ScannedFile {
  title: string;
  artist: string;
  albumArtist: string | null;
  album: string | null;
  trackNo: number | null;
  discNo: number | null;
  year: number | null;
  genre: string | null;
  durationMs: number | null;
  codec: string | null;
  /** kbps */
  bitrate: number | null;
  sampleRate: number | null;
  cover: Uint8Array | null;
  problem: string | null;
}

const clean = (v: string | null | undefined): string | null => {
  const s = v?.replace(/\0/g, '').trim();
  return s ? s : null;
};

/** Título a partir del nombre del archivo: sin extensión ni número de pista delante. */
export function titleFromFilename(relPath: string): string {
  const name = basename(relPath, extname(relPath));
  return name.replace(/^\d+[\s.\-_]*/, '').trim() || name.trim();
}

function artistFromFolder(relPath: string): string {
  const dir = dirname(relPath);
  return dir === '.' ? 'Desconocido' : basename(dir);
}

/** Lee las etiquetas de un archivo. Si faltan, completa con el nombre del archivo y la carpeta. */
export async function readTrackFile(absPath: string, relPath: string): Promise<ScannedFile> {
  const fallback: ScannedFile = {
    title: titleFromFilename(relPath), artist: artistFromFolder(relPath), albumArtist: null, album: null,
    trackNo: null, discNo: null, year: null, genre: null, durationMs: null, codec: null, bitrate: null,
    sampleRate: null, cover: null, problem: null,
  };
  let meta;
  try {
    meta = await parseFile(absPath, { duration: true, skipPostHeaders: true });
  } catch {
    return { ...fallback, problem: 'no se puede leer' };
  }
  const { common, format } = meta;
  if (!format.duration && !format.codec) return { ...fallback, problem: 'no se puede leer' };
  const title = clean(common.title);
  const artist = clean(common.artist) ?? clean(common.artists?.[0]);
  return {
    title: title ?? fallback.title,
    artist: artist ?? fallback.artist,
    albumArtist: clean(common.albumArtist),
    album: clean(common.album),
    trackNo: common.trackNumber ?? null,
    discNo: common.discNumber ?? null,
    year: common.year ?? null,
    genre: clean(common.genres?.[0]),
    durationMs: format.duration ? Math.round(format.duration * 1000) : null,
    codec: clean(format.codec)?.toLowerCase() ?? null,
    bitrate: format.bitrate ? Math.round(format.bitrate / 1000) : null,
    sampleRate: format.sampleRate ?? null,
    cover: common.picture?.[0]?.data ?? null,
    problem: !title && !artist ? 'sin etiquetas' : null,
  };
}
