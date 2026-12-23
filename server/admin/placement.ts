import { chmod, copyFile, link, mkdir, unlink, constants } from 'node:fs/promises';
import { existsSync } from 'node:fs';
import { extname, join, resolve, sep } from 'node:path';
import type { DatabaseSync } from 'node:sqlite';
import type { Config } from '../config.ts';
import { audioHash } from '../ffmpeg.ts';
import { readTrackFile } from '../scanner/tags.ts';
import { AUDIO_EXTENSIONS, indexFile } from '../scanner/scan.ts';

export type PlaceResult =
  | { status: 'added'; path: string; trackId: string | null }
  | { status: 'duplicate'; path?: string; trackId: string }
  | { status: 'rejected'; reason: string };

export const UNIDENTIFIED_DIR = '_sin_identificar';

const MAX_CHARS = 120;
/** ext4 admite 255 bytes por nombre; dejamos sitio para « (12)» y la extensión. */
const MAX_BYTES = 200;

/** Corta a como mucho 120 caracteres y 200 bytes en UTF-8, sin partir un carácter (emojis incluidos). */
function cut(s: string): string {
  let out = '';
  let bytes = 0;
  let chars = 0;
  for (const ch of s) {
    const b = Buffer.byteLength(ch);
    if (chars + ch.length > MAX_CHARS || bytes + b > MAX_BYTES) break;
    out += ch;
    bytes += b;
    chars += ch.length;
  }
  return out;
}

/** Un segmento de ruta seguro: sin separadores ni caracteres prohibidos, sin puntos al principio, de longitud acotada. */
export function sanitizeSegment(s: string): string {
  const clean = cut(
    s
      .normalize('NFC')
      .replace(/[/\\:*?"<>|\p{Cc}]/gu, '')
      .replace(/^[.\s]+|[.\s]+$/g, ''),
  ).trim();
  return clean && clean !== '.' && clean !== '..' ? clean : '_';
}

/** Nombre de archivo seguro conservando la extensión. */
function sanitizeFileName(name: string): string {
  const ext = extname(name).toLowerCase();
  const base = sanitizeSegment(name.slice(0, name.length - extname(name).length));
  return `${base}${ext}`;
}

const errCode = (e: unknown) => (e as NodeJS.ErrnoException).code;

/**
 * Pone el archivo en dir/file, o en « (2)», « (3)»… si ya existe: nunca sobrescribe, ni aunque dos subidas
 * acaben en el mismo nombre a la vez. Primero prueba con un enlace duro (instantáneo si está en el mismo
 * disco); si no se puede, copia. Devuelve el nombre usado.
 */
async function putUnique(src: string, dir: string, file: string): Promise<string> {
  const ext = extname(file);
  const base = file.slice(0, file.length - ext.length);
  for (let i = 1; i < 1000; i++) {
    const name = i === 1 ? file : `${base} (${i})${ext}`;
    const dest = join(dir, name);
    if (existsSync(dest)) continue;
    try {
      try {
        await link(src, dest);
      } catch (e) {
        if (!['EXDEV', 'EPERM', 'ENOTSUP', 'EMLINK'].includes(errCode(e) ?? '')) throw e;
        await copyFile(src, dest, constants.COPYFILE_EXCL);
      }
      return name;
    } catch (e) {
      if (errCode(e) !== 'EEXIST') throw e;
    }
  }
  throw Object.assign(new Error('Demasiados archivos con ese nombre.'), { code: 'EEXIST' });
}

/**
 * Coloca un archivo subido en MUSIC_DIR/Artista/Álbum/nombre (o en _sin_identificar) y lo indexa.
 * Nunca sobrescribe y nunca sale de MUSIC_DIR. Borra el archivo temporal pase lo que pase.
 */
export async function placeUpload(db: DatabaseSync, config: Config, partPath: string, originalName: string): Promise<PlaceResult> {
  try {
    const fileName = sanitizeFileName(originalName);
    if (!AUDIO_EXTENSIONS.has(extname(fileName))) return { status: 'rejected', reason: 'Formato no admitido.' };

    const info = await readTrackFile(partPath, fileName);
    if (info.problem === 'no se puede leer') return { status: 'rejected', reason: 'No es un archivo de audio válido.' };
    let id: string;
    try {
      id = await audioHash(partPath);
    } catch {
      return { status: 'rejected', reason: 'No es un archivo de audio válido.' };
    }
    const existing = db.prepare('SELECT path FROM files WHERE track_id = ? ORDER BY path LIMIT 1').get(id) as { path: string } | undefined;
    if (existing) return { status: 'duplicate', path: existing.path, trackId: id };

    const segments =
      info.problem === 'sin etiquetas'
        ? [UNIDENTIFIED_DIR]
        : [sanitizeSegment(info.albumArtist ?? info.artist), ...(info.album ? [sanitizeSegment(info.album)] : [])];
    const root = resolve(config.musicDir);
    const dir = resolve(root, ...segments);
    if (!dir.startsWith(root + sep)) return { status: 'rejected', reason: 'Ruta no válida.' };
    let name: string;
    try {
      await mkdir(dir, { recursive: true });
      name = await putUnique(partPath, dir, fileName);
    } catch (e) {
      console.error('No se ha podido guardar una subida:', e);
      return { status: 'rejected', reason: `No se ha podido guardar en ${segments.join('/')} (${errCode(e) ?? 'error'}).` };
    }
    const dest = join(dir, name);
    await chmod(dest, 0o664);
    const r = await indexFile(db, config, dest, Date.now(), id);
    return { status: 'added', path: [...segments, name].join('/'), trackId: r.trackId };
  } finally {
    await unlink(partPath).catch(() => {});
  }
}
