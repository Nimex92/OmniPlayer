import { run } from '../ffmpeg.ts';
import type { VideoSyncPoint } from '../../src/api/videoSync.ts';

/**
 * Sincronizar un videoclip con la canción de la biblioteca comparando su sonido.
 * Se usa la «fuerza de los golpes» (cuánto sube la energía cada 20 ms): no depende del volumen ni de la calidad, y
 * marca el ritmo de esa grabación en concreto, así que otra grabación (un directo, una versión) no encaja.
 */

export const FRAME_MS = 20;
const RATE = 2000;
const SAMPLES = (RATE * FRAME_MS) / 1000;

/** Fuerza de los golpes cada 20 ms (de los primeros `maxSec` segundos). */
export async function envelope(path: string, maxSec = 600): Promise<Float32Array> {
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

/** Tramos de 10 s: cada uno busca su desfase por separado. */
const WIN = 500;
/** Lo que debe parecerse un tramo para contar (correlación de Pearson). */
const WIN_MIN_R = 0.4;
/** Dos tramos «coinciden» si su desfase difiere como mucho 60 ms. */
const SAME = 3;
/**
 * Lo que puede cambiar el desfase a lo largo del clip (imágenes o pausas añadidas). Más que esto es un trozo que se
 * repite en otra parte de la canción (estribillos, bucles), no la sincronía.
 */
const MAX_JUMP_MS = 30_000;

function pearson(a: Float32Array, aFrom: number, b: Float32Array, bFrom: number, n: number): number {
  let sa = 0, sb = 0, saa = 0, sbb = 0, sab = 0;
  for (let i = 0; i < n; i++) {
    const x = a[aFrom + i]!;
    const y = b[bFrom + i]!;
    sa += x; sb += y; saa += x * x; sbb += y * y; sab += x * y;
  }
  const den = Math.sqrt((saa - (sa * sa) / n) * (sbb - (sb * sb) / n));
  return den > 0 ? (sab - (sa * sb) / n) / den : 0;
}

/**
 * ¿Es el clip la misma grabación que la canción, y cómo se sincroniza? Cada tramo de 10 s de la canción busca su
 * desfase en el clip (de −10 s a +90 s). Un tramo cuenta si encaja bien y coincide con el de al lado: con otra
 * grabación eso no pasa por casualidad, y si su desfase no se aleja más de 30 s del que tiene la mayor parte. `score` es la parte de los tramos que cuentan (0–1) y `sync`, los desfases
 * (cambian donde el clip tiene imágenes o pausas añadidas).
 */
export function matchClip(song: Float32Array, clip: Float32Array, minMs = -10_000, maxMs = 90_000): { score: number; sync: VideoSyncPoint[] } {
  const minLag = Math.ceil(minMs / FRAME_MS);
  const maxLag = Math.floor(maxMs / FRAME_MS);
  const wins: { at: number; lag: number; r: number }[] = [];
  for (let at = 0; at + WIN <= song.length; at += WIN) {
    let best = { at, lag: 0, r: -1 };
    for (let lag = Math.max(minLag, -at); lag <= maxLag && at + lag + WIN <= clip.length; lag++) {
      const r = pearson(song, at, clip, at + lag, WIN);
      if (r > best.r) best = { at, lag, r };
    }
    wins.push(best);
  }
  const good = (i: number) => {
    const w = wins[i];
    if (!w || w.r < WIN_MIN_R) return false;
    return [wins[i - 1], wins[i + 1]].some((n) => n && n.r >= WIN_MIN_R && Math.abs(n.lag - w.lag) <= SAME);
  };
  // El desfase de referencia: el del tramo seguido más largo de la canción que encaja con el mismo desfase.
  let anchor = 0;
  let bestRun = 0;
  for (let i = 0, streak = 0; i < wins.length; i++) {
    streak = good(i) && i > 0 && good(i - 1) && Math.abs(wins[i]!.lag - wins[i - 1]!.lag) <= SAME ? streak + 1 : good(i) ? 1 : 0;
    if (streak > bestRun) [bestRun, anchor] = [streak, wins[i]!.lag];
  }
  const sync: VideoSyncPoint[] = [];
  let count = 0;
  wins.forEach((w, i) => {
    if (!good(i) || Math.abs(w.lag - anchor) * FRAME_MS > MAX_JUMP_MS) return;
    count++;
    const offsetMs = w.lag * FRAME_MS;
    const last = sync.at(-1);
    if (!last) sync.push({ atMs: 0, offsetMs });
    else if (Math.abs(last.offsetMs - offsetMs) > SAME * FRAME_MS) sync.push({ atMs: w.at * FRAME_MS, offsetMs });
  });
  return { score: wins.length ? count / wins.length : 0, sync };
}
