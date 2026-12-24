import { execFileSync } from 'node:child_process';
import { mkdtempSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { describe, expect, it } from 'vitest';
import { envelope, matchClip } from '../../server/downloads/sync.ts';
import { offsetAt } from '../../src/api/videoSync.ts';

const dir = mkdtempSync(join(tmpdir(), 'omni-sync-'));
const expr = (seed: number) => `0.6*sin(2*PI*(300+${seed * 37})*t)*gt(sin(2*PI*${0.7 + seed * 0.13}*t)+sin(2*PI*${1.9 + seed * 0.071}*t)+sin(2*PI*0.31*t),0.4)`;
const enc = (name: string, graph: string) => {
  const out = join(dir, name);
  execFileSync('ffmpeg', ['-v', 'error', '-y', '-filter_complex', graph, '-c:a', 'aac', '-b:a', '96k', out]);
  return out;
};
/** Audio «con ritmo» de 60 s: un tono que se enciende y apaga de forma irregular (como una canción). */
const src = (seed: number, d = 60) => `aevalsrc='${expr(seed)}':s=44100:d=${d}`;

describe('sincronizar el clip con la canción', () => {
  const lib = enc('lib.m4a', src(3));

  it('un clip con 7 s de intro: +7000 ms en toda la canción', async () => {
    const clip = enc('intro.m4a', `${src(3)},adelay=7000:all=1`);
    const m = matchClip(await envelope(lib), await envelope(clip));
    expect(m.score).toBeGreaterThan(0.7);
    for (const at of [1000, 30_000, 55_000]) expect(Math.abs(offsetAt(m.sync, at) - 7000)).toBeLessThanOrEqual(40);
  });

  it('un clip que empieza 3 s más tarde en la canción: −3000 ms', async () => {
    const clip = enc('recortado.m4a', `${src(3)},atrim=start=3,asetpts=PTS-STARTPTS`);
    const m = matchClip(await envelope(lib), await envelope(clip));
    expect(m.score).toBeGreaterThan(0.7);
    expect(Math.abs(offsetAt(m.sync, 30_000) + 3000)).toBeLessThanOrEqual(40);
  });

  it('un clip montado con 4 s de imágenes añadidas a mitad: el desfase cambia ahí', async () => {
    const clip = enc(
      'montado.m4a',
      `${src(3)},asplit[a][b];[a]atrim=0:25,asetpts=PTS-STARTPTS[p1];[b]atrim=start=25,asetpts=PTS-STARTPTS[p2];anoisesrc=a=0.02:d=4:r=44100[n];[p1][n][p2]concat=n=3:v=0:a=1`,
    );
    const m = matchClip(await envelope(lib), await envelope(clip));
    expect(m.score).toBeGreaterThan(0.5);
    expect(Math.abs(offsetAt(m.sync, 5000))).toBeLessThanOrEqual(40);
    expect(Math.abs(offsetAt(m.sync, 45_000) - 4000)).toBeLessThanOrEqual(40);
  });

  it('otra grabación: no encaja', async () => {
    const other = enc('otra.m4a', src(8));
    expect(matchClip(await envelope(lib), await envelope(other)).score).toBeLessThan(0.3);
  });
});

describe('canciones repetitivas', () => {
  it('un trozo que se repite mucho más adelante en el clip no cuenta: manda el desfase de casi toda la canción', () => {
    // Canción de 60 s. Clip: 10 s de intro + la canción (desfase +10 s) + otra vez sus primeros 20 s, más nítidos
    // (en el segundo 70 del clip). Los primeros tramos encajan mejor a +70 s, pero es la repetición, no la sincronía.
    let seed = 7;
    const rnd = () => ((seed = (seed * 16807) % 2147483647) / 2147483647);
    const song = Float32Array.from({ length: 3000 }, () => (rnd() < 0.15 ? rnd() : 0));
    const clip = new Float32Array(500 + 3000 + 1000 + 200);
    clip.set(song, 500);
    for (let i = 0; i < 1000; i++) clip[500 + i] = clip[500 + i]! * 0.7 + (rnd() < 0.1 ? rnd() * 0.5 : 0);
    clip.set(song.subarray(0, 1000), 3500);
    const m = matchClip(song, clip);
    expect(m.sync).toEqual([{ atMs: 0, offsetMs: 10_000 }]);
    expect(m.score).toBeGreaterThan(0.5);
  });
});

describe('offsetAt', () => {
  it('el desfase vigente en cada momento (antes del primero, el primero)', () => {
    const sync = [{ atMs: 0, offsetMs: 6800 }, { atMs: 50_000, offsetMs: 11_340 }, { atMs: 70_000, offsetMs: 13_240 }];
    expect(offsetAt(sync, 0)).toBe(6800);
    expect(offsetAt(sync, 49_999)).toBe(6800);
    expect(offsetAt(sync, 60_000)).toBe(11_340);
    expect(offsetAt(sync, 200_000)).toBe(13_240);
    expect(offsetAt([], 1000)).toBe(0);
  });
});
