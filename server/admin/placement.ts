import { chmod, copyFile, mkdir, unlink, constants } from 'node:fs/promises';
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

/** Un segmento de ruta seguro: sin separadores ni caracteres prohibidos, sin puntos al principio, como mucho 120 caracteres. */
export function sanitizeSegment(s: string): string {
  const clean = s
    .normalize('NFC')
    .replace(/[/\\:*?"<>|\p{Cc}]/gu, '')
    .replace(/^[.\s]+|[.\s]+$/g, '')
    .slice(0, 120)
    .trim();
  return clean && clean !== '.' && clean !== '..' ? clean : '_';
}

/** Nombre de archivo seguro conservando la extensión. */
function sanitizeFileName(name: string): string {
  const ext = extname(name).toLowerCase();
  const base = sanitizeSegment(name.slice(0, name.length - extname(name).length));
  return `${base}${ext}`;
}

/** Añade « (2)», « (3)»… antes de la extensión hasta encontrar un nombre libre. */
function freeName(dir: string, file: string): string {
  if (!existsSync(join(dir, file))) return file;
  const ext = extname(file);
  const base = file.slice(0, file.length - ext.length);
  for (let i = 2; ; i++) {
    const candidate = `${base} (${i})${ext}`;
    if (!existsSync(join(dir, candidate))) return candidate;
  }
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
    await mkdir(dir, { recursive: true });
    const dest = join(dir, freeName(dir, fileName));
    await copyFile(partPath, dest, constants.COPYFILE_EXCL);
    await chmod(dest, 0o664);
    const r = await indexFile(db, config, dest);
    return { status: 'added', path: [...segments, dest.slice(dir.length + 1)].join('/'), trackId: r.trackId };
  } finally {
    await unlink(partPath).catch(() => {});
  }
}
