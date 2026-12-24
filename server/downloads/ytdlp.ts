import { spawn } from 'node:child_process';
import { join } from 'node:path';
import type { Candidate } from './pick.ts';

/** Fallo de yt-dlp con un motivo legible (la última línea de error que dio). */
export class YtdlpError extends Error {}

export interface Ytdlp {
  /** Los primeros resultados de YouTube para «artista - título». */
  search(query: string, n?: number): Promise<Candidate[]>;
  /**
   * Descarga un vídeo de YouTube en `dir` (como `<name o id>.<ext>`) y devuelve la ruta del archivo. Formatos: `audio`
   * (la canción: el mejor audio, M4A si hay), `video` (el clip: H.264 hasta 720p, sin sonido) y `clip-audio` (el audio
   * del clip, solo para sincronizarlo).
   */
  download(videoId: string, dir: string, onProgress?: (percent: number) => void, opts?: { format?: DownloadFormat; name?: string }): Promise<string>;
  /** `yt-dlp -U`: YouTube lo rompe a menudo. */
  update(): Promise<void>;
}

const PROGRESS = /^descarga\s+([\d.]+)%/;

export type DownloadFormat = 'audio' | 'video' | 'clip-audio';
const FORMATS: Record<DownloadFormat, string> = {
  audio: 'bestaudio[ext=m4a]/bestaudio',
  // 136: H.264 720p sin sonido (lo reproduce el iPhone tal cual); si no lo hay, el mejor H.264 hasta 720p.
  video: '136/bv*[height<=720][vcodec^=avc1][ext=mp4]',
  'clip-audio': '140/bestaudio[ext=m4a]/bestaudio',
};

function exec(bin: string, args: string[], timeoutMs: number, onLine?: (line: string) => void): Promise<string[]> {
  return new Promise((resolve, reject) => {
    const p = spawn(bin, args, { stdio: ['ignore', 'pipe', 'pipe'], timeout: timeoutMs, killSignal: 'SIGKILL' });
    const lines: string[] = [];
    let buf = '';
    let err = '';
    p.stdout.on('data', (d: Buffer) => {
      buf += d.toString();
      let i: number;
      while ((i = buf.indexOf('\n')) >= 0) {
        const line = buf.slice(0, i).trimEnd();
        buf = buf.slice(i + 1);
        if (!line) continue;
        lines.push(line);
        onLine?.(line);
      }
    });
    p.stderr.on('data', (d: Buffer) => (err += d.toString()));
    p.on('error', (e) => reject(new YtdlpError(`No se ha podido ejecutar yt-dlp: ${e.message}`)));
    p.on('close', (code, signal) => {
      if (buf.trim()) lines.push(buf.trim());
      if (code === 0) return resolve(lines);
      const last = err.trim().split('\n').filter((l) => l.startsWith('ERROR')).at(-1) ?? err.trim().split('\n').at(-1) ?? '';
      reject(new YtdlpError(signal ? 'yt-dlp ha tardado demasiado.' : `yt-dlp ha fallado: ${last.replace(/^ERROR:\s*/, '').slice(0, 300)}`));
    });
  });
}

export function makeYtdlp(opts: { bin: string; timeoutMs?: number }): Ytdlp {
  const { bin } = opts;
  const timeoutMs = opts.timeoutMs ?? 5 * 60_000;
  // YouTube necesita ejecutar JavaScript para dar los enlaces: se usa el propio Node del contenedor.
  const common = ['--no-warnings', '--no-config', '--js-runtimes', 'node'];
  return {
    async search(query, n = 8) {
      const lines = await exec(bin, [...common, '--flat-playlist', '--dump-json', '--', `ytsearch${n}:${query}`], 60_000);
      const out: Candidate[] = [];
      for (const l of lines) {
        try {
          const j = JSON.parse(l) as { id?: string; title?: string; channel?: string; uploader?: string; duration?: number | null };
          if (j.id && j.title) out.push({ id: j.id, title: j.title, channel: j.channel ?? j.uploader ?? '', durationSec: typeof j.duration === 'number' ? j.duration : null });
        } catch {
          // línea que no es JSON: se ignora
        }
      }
      return out;
    },
    async download(videoId, dir, onProgress, how = {}) {
      if (!/^[\w-]{1,64}$/.test(videoId) || videoId.startsWith('-')) throw new YtdlpError(`ID de vídeo no válido: ${videoId}`);
      const lines = await exec(
        bin,
        [
          ...common,
          '--no-playlist',
          '-f', FORMATS[how.format ?? 'audio'],
          '--no-simulate', '--progress', '--newline',
          '--progress-template', 'download:descarga %(progress._percent_str)s',
          '--print', 'after_move:filepath',
          '-o', join(dir, `${how.name ? how.name.replace(/[^\w-]/g, '_') : '%(id)s'}.%(ext)s`),
          '--', `https://www.youtube.com/watch?v=${videoId}`,
        ],
        timeoutMs,
        (line) => {
          const m = PROGRESS.exec(line);
          if (m) onProgress?.(Number(m[1]));
        },
      );
      const file = lines.filter((l) => !PROGRESS.test(l)).at(-1);
      if (!file) throw new YtdlpError('yt-dlp no ha dicho dónde dejó el archivo.');
      return file;
    },
    async update() {
      await exec(bin, ['-U'], 120_000);
    },
  };
}

const SAFE_ID = /^[\w-]{1,64}$/;
/**
 * El vídeo de un enlace de YouTube (watch?v=, youtu.be/, shorts/, music.youtube.com, con o sin lista) o de un id
 * suelto. Cualquier otra cosa: null. El id sale limpio para pasárselo a yt-dlp.
 */
export function youtubeIdFrom(input: string): string | null {
  const s = input.trim();
  const ok = (id: string | null | undefined) => (id && SAFE_ID.test(id) && !id.startsWith('-') ? id : null);
  if (/^[\w-]{11}$/.test(s)) return ok(s);
  let u: URL;
  try {
    u = new URL(s);
  } catch {
    return null;
  }
  if (u.protocol !== 'https:' && u.protocol !== 'http:') return null;
  const host = u.hostname.replace(/^(www|m|music)\./, '');
  if (host === 'youtu.be') return ok(u.pathname.split('/')[1]);
  if (host !== 'youtube.com') return null;
  if (u.pathname === '/watch') return ok(u.searchParams.get('v'));
  return ok(/^\/(?:shorts|embed|live)\/([^/]+)/.exec(u.pathname)?.[1]);
}
