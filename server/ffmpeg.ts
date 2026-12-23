import { spawn } from 'node:child_process';

/** Ejecuta un programa y devuelve su salida estándar; falla si el código de salida no es 0. */
/** timeoutMs: pasado ese tiempo se mata el proceso (un ffmpeg colgado no ocupa un hueco de conversión para siempre). */
export function run(cmd: string, args: string[], input?: Uint8Array, timeoutMs = 10 * 60_000): Promise<Buffer> {
  return new Promise((resolve, reject) => {
    const p = spawn(cmd, args, { stdio: [input ? 'pipe' : 'ignore', 'pipe', 'pipe'], timeout: timeoutMs, killSignal: 'SIGKILL' });
    const out: Buffer[] = [];
    let err = '';
    p.stdout!.on('data', (d: Buffer) => out.push(d));
    p.stderr!.on('data', (d: Buffer) => (err += d.toString()));
    p.on('error', reject);
    p.on('close', (code) => (code === 0 ? resolve(Buffer.concat(out)) : reject(new Error(`${cmd} terminó con ${code}: ${err.slice(0, 500)}`))));
    if (input) {
      p.stdin!.on('error', () => {}); // ffmpeg puede cerrar la entrada antes de tiempo
      p.stdin!.end(input);
    }
  });
}

/** MD5 del flujo de audio, sin etiquetas ni carátula: no cambia al retocar las etiquetas ni al mover el archivo. */
export async function audioHash(absPath: string): Promise<string> {
  const out = (await run('ffmpeg', ['-v', 'error', '-i', absPath, '-map', '0:a:0', '-c', 'copy', '-f', 'md5', '-'])).toString();
  const m = /MD5=([0-9a-f]{32})/.exec(out);
  if (!m) throw new Error(`ffmpeg no ha dado el MD5 de ${absPath}`);
  return m[1]!;
}

/** Convierte a AAC-LC 160 kbps en M4A con faststart (la versión ligera). `dest` puede tener cualquier extensión. */
export async function transcodeAac(src: string, dest: string): Promise<void> {
  await run('ffmpeg', ['-v', 'error', '-y', '-i', src, '-map', '0:a:0', '-vn', '-c:a', 'aac', '-b:a', '160k', '-movflags', '+faststart', '-f', 'ipod', dest]);
}

/** Miniatura cuadrada en JPEG de `size` px a partir de una imagen (bytes o ruta). */
export async function makeThumbnail(src: Uint8Array | string, dest: string, size: number): Promise<void> {
  const input = typeof src === 'string' ? src : 'pipe:0';
  await run(
    'ffmpeg',
    ['-v', 'error', '-y', '-i', input, '-vf', `scale=${size}:${size}:force_original_aspect_ratio=increase,crop=${size}:${size}`, '-frames:v', '1', '-q:v', '3', '-f', 'mjpeg', dest],
    typeof src === 'string' ? undefined : src,
  );
}
