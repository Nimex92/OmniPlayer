import { execFileSync } from 'node:child_process';
import { mkdtempSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { describe, expect, it } from 'vitest';
import { envelope, findOffset } from '../../server/downloads/sync.ts';

const dir = mkdtempSync(join(tmpdir(), 'omni-sync-'));
/** Audio «con ritmo»: un tono que se enciende y apaga de forma irregular (como una canción), según la semilla. */
const song = (name: string, seed: number, seconds: number, opts: { delay?: number; trim?: number; noise?: boolean } = {}) => {
  const out = join(dir, name);
  const expr = `0.6*sin(2*PI*(300+${seed * 37})*t)*gt(sin(2*PI*${0.7 + seed * 0.13}*t)+sin(2*PI*${1.9 + seed * 0.071}*t)+sin(2*PI*0.31*t),0.4)`;
  const filters = [`aevalsrc='${expr}':s=44100:d=${seconds}`];
  if (opts.trim) filters.push(`atrim=start=${opts.trim},asetpts=PTS-STARTPTS`);
  if (opts.delay) filters.push(`adelay=${opts.delay * 1000}:all=1`);
  if (opts.noise) filters.push('aformat=channel_layouts=mono[a];anoisesrc=a=0.05:d=200[n];[a][n]amix=inputs=2:duration=first');
  execFileSync('ffmpeg', ['-v', 'error', '-y', '-filter_complex', filters.join(','), '-c:a', 'aac', '-b:a', '96k', out]);
  return out;
};

describe('desfase entre el clip y la canción', () => {
  const lib = song('lib.m4a', 3, 40);
  it('un clip con 7 s de intro: desfase +7000 ms y la misma grabación', async () => {
    const clip = song('intro.m4a', 3, 40, { delay: 7, noise: true });
    const r = findOffset(await envelope(lib), await envelope(clip));
    expect(Math.abs(r.offsetMs - 7000)).toBeLessThanOrEqual(40);
    expect(r.score).toBeGreaterThan(0.7);
  });

  it('un clip que empieza 3 s más tarde en la canción: desfase −3000 ms', async () => {
    const clip = song('recortado.m4a', 3, 40, { trim: 3 });
    const r = findOffset(await envelope(lib), await envelope(clip));
    expect(Math.abs(r.offsetMs + 3000)).toBeLessThanOrEqual(40);
    expect(r.score).toBeGreaterThan(0.7);
  });

  it('otra grabación: puntuación baja', async () => {
    const other = song('otra.m4a', 8, 40);
    expect(findOffset(await envelope(lib), await envelope(other)).score).toBeLessThan(0.5);
  });
});
