import { run } from '../ffmpeg.ts';

/**
 * Sincronizar un videoclip con la canción de la biblioteca comparando su sonido.
 * Se usa la «fuerza de los golpes» (cuánto sube la energía cada 20 ms): no depende del volumen ni de la calidad, y
 * marca el ritmo de esa grabación en concreto, así que otra grabación (un directo, una versión) no encaja.
 */

export const FRAME_MS = 20;
const RATE = 2000;
const SAMPLES = (RATE * FRAME_MS) / 1000;

/** Fuerza de los golpes cada 20 ms de los primeros `maxSec` segundos. */
export async function envelope(path: string, maxSec = 150): Promise<Float32Array> {
  const pcm = await run('ffmpeg', ['-v', 'error', '-i', path, '-t', String(maxSec), '-map', '0:a:0', '-ac', '1', '-ar', String(RATE), '-f', 's16le', '-']);
  const s = new Int16Array(pcm.buffer, pcm.byteOffset, Math.floor(pcm.length / 2));
  const frames = Math.floor(s.length / SAMPLES);
  const out = new Float32Array(frames);
  let prev = 0;
  for (let f = 0; f < frames; f++) {
    let e = 0;
    for (let i = f * SAMPLES; i < (f + 1) * SAMPLES; i++) e += (s[i]! / 32768) ** 2;
    const log = Math.log10(e / SAMPLES + 1e-7);
    out[f] = f === 0 ? 0 : Math.max(0, log - prev);
    prev = log;
  }
  return out;
}

/**
 * El desfase (ms) tal que `momento del clip = momento de la canción + desfase`, buscado entre −10 s y +90 s, y lo
 * bien que encaja (correlación de Pearson, de −1 a 1). Con menos de 10 s en común no se considera.
 */
export function findOffset(song: Float32Array, clip: Float32Array, minMs = -10_000, maxMs = 90_000): { offsetMs: number; score: number } {
  const minOverlap = Math.min(500, Math.floor(Math.min(song.length, clip.length) * 0.5));
  let best = { offsetMs: 0, score: -1 };
  for (let lag = Math.ceil(minMs / FRAME_MS); lag <= Math.floor(maxMs / FRAME_MS); lag++) {
    const from = Math.max(0, -lag);
    const to = Math.min(song.length, clip.length - lag);
    const n = to - from;
    if (n < minOverlap) continue;
    let sa = 0, sb = 0, saa = 0, sbb = 0, sab = 0;
    for (let i = from; i < to; i++) {
      const a = song[i]!;
      const b = clip[i + lag]!;
      sa += a; sb += b; saa += a * a; sbb += b * b; sab += a * b;
    }
    const cov = sab - (sa * sb) / n;
    const den = Math.sqrt((saa - (sa * sa) / n) * (sbb - (sb * sb) / n));
    const r = den > 0 ? cov / den : 0;
    if (r > best.score) best = { offsetMs: lag * FRAME_MS, score: r };
  }
  return best;
}
