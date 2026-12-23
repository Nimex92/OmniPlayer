import { execFileSync } from 'node:child_process';
import { existsSync, mkdirSync, mkdtempSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { dirname, join } from 'node:path';

export interface AudioOptions {
  format?: 'flac' | 'mp3' | 'm4a';
  seconds?: number;
  /** Cambia la frecuencia para que cada archivo tenga un audio (y un ID) distinto. */
  freq?: number;
  tags?: Record<string, string>;
  cover?: boolean;
  /** Solo para MP3: bitrate en kbps (por defecto 128). */
  kbps?: number;
}

let cachedCover: string | null = null;
function coverJpg(): string {
  if (cachedCover && existsSync(cachedCover)) return cachedCover;
  const out = join(mkdtempSync(join(tmpdir(), 'omniplayer-cover-')), 'cover.jpg');
  execFileSync('ffmpeg', ['-v', 'error', '-y', '-f', 'lavfi', '-i', 'color=c=red:s=64x64', '-frames:v', '1', out]);
  return (cachedCover = out);
}

/** Genera un archivo de audio de prueba con ffmpeg (tono senoidal) y devuelve su ruta absoluta. */
export function makeAudio(dir: string, relPath: string, opts: AudioOptions = {}): string {
  const { format = 'flac', seconds = 2, freq = 440, tags = {}, cover = false, kbps = 128 } = opts;
  const out = join(dir, relPath);
  mkdirSync(dirname(out), { recursive: true });
  const args = ['-v', 'error', '-y', '-f', 'lavfi', '-i', `sine=frequency=${freq}:duration=${seconds}`];
  // La carátula sale de un JPEG (una sola imagen): con una fuente lavfi y -frames:v, ffmpeg cortaría también el audio.
  if (cover) args.push('-i', coverJpg(), '-map', '0', '-map', '1', '-c:v', 'copy', '-disposition:v', 'attached_pic');
  if (format === 'mp3') args.push('-c:a', 'libmp3lame', '-b:a', `${kbps}k`);
  if (format === 'm4a') args.push('-c:a', 'aac', '-b:a', '128k');
  for (const [k, v] of Object.entries(tags)) args.push('-metadata', `${k}=${v}`);
  args.push('-f', format === 'm4a' ? 'ipod' : format, out);
  execFileSync('ffmpeg', args);
  return out;
}

/** Reescribe las etiquetas de un archivo sin tocar el audio (como haría Picard). */
export function retag(path: string, tags: Record<string, string>): void {
  const tmp = `${path}.tmp${path.slice(path.lastIndexOf('.'))}`;
  const args = ['-v', 'error', '-y', '-i', path, '-map', '0', '-c', 'copy'];
  for (const [k, v] of Object.entries(tags)) args.push('-metadata', `${k}=${v}`);
  execFileSync('ffmpeg', [...args, tmp]);
  execFileSync('mv', [tmp, path]);
}
