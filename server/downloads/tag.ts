import { extname } from 'node:path';
import { run } from '../ffmpeg.ts';

export interface TrackMeta {
  title: string;
  artist: string;
  albumArtist: string;
  album: string;
  track: number | null;
  disc: number | null;
  year: number | null;
}

/**
 * Escribe en `dest` (M4A) el audio de `src` con las etiquetas y la portada de Deezer.
 * Si ya es M4A/AAC no se recodifica (no se pierde calidad); si no, se convierte a AAC 192 kbps.
 */
export async function tagFile(src: string, dest: string, meta: TrackMeta, coverPath: string | null): Promise<void> {
  const copy = extname(src).toLowerCase() === '.m4a';
  const tags: [string, string | number | null][] = [
    ['title', meta.title],
    ['artist', meta.artist],
    ['album_artist', meta.albumArtist],
    ['album', meta.album],
    ['track', meta.track],
    ['disc', meta.disc],
    ['date', meta.year],
    ['comment', 'Descargado por OmniPlayer'],
  ];
  const args = ['-v', 'error', '-y', '-i', src];
  if (coverPath) args.push('-i', coverPath);
  args.push('-map', '0:a:0');
  if (coverPath) args.push('-map', '1:v:0', '-c:v', 'mjpeg', '-disposition:v:0', 'attached_pic');
  args.push('-c:a', ...(copy ? ['copy'] : ['aac', '-b:a', '192k']), '-map_metadata', '-1');
  for (const [k, v] of tags) if (v !== null && v !== '') args.push('-metadata', `${k}=${v}`);
  args.push('-movflags', '+faststart', '-f', 'mp4', dest);
  await run('ffmpeg', args);
}
