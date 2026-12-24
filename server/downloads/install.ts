import { chmod, copyFile, mkdir, stat } from 'node:fs/promises';
import { dirname } from 'node:path';

/** yt-dlp que trae la imagen (Dockerfile). */
export const IMAGE_YTDLP = '/usr/local/bin/yt-dlp';

/**
 * Deja yt-dlp en `bin` (dentro de DATA_DIR, con permiso de escritura, para que «yt-dlp -U» pueda actualizarse solo).
 * Si ya estaba no se toca: puede ser más nuevo que el de la imagen. Devuelve si hay yt-dlp.
 */
export async function installYtdlp(bin: string, image = IMAGE_YTDLP): Promise<boolean> {
  if (await stat(bin).then(() => true, () => false)) return true;
  if (!(await stat(image).then(() => true, () => false))) return false;
  await mkdir(dirname(bin), { recursive: true });
  await copyFile(image, bin);
  await chmod(bin, 0o755);
  return true;
}
