import { execFileSync } from 'node:child_process';
import { mkdtempSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { describe, expect, it } from 'vitest';
import { tagFile } from '../../server/downloads/tag.ts';
import { readTrackFile } from '../../server/scanner/tags.ts';
import { audioHash } from '../../server/ffmpeg.ts';

const dir = mkdtempSync(join(tmpdir(), 'omni-tag-'));
const make = (name: string, args: string[]) => {
  const f = join(dir, name);
  execFileSync('ffmpeg', ['-v', 'error', '-y', '-f', 'lavfi', '-i', 'sine=frequency=440:duration=2', ...args, f]);
  return f;
};
const cover = join(dir, 'cover.jpg');
execFileSync('ffmpeg', ['-v', 'error', '-y', '-f', 'lavfi', '-i', 'color=c=purple:s=64x64', '-frames:v', '1', cover]);
const meta = { title: 'Bring Me to Life', artist: 'Evanescence', albumArtist: 'Evanescence', album: 'Fallen', track: 2, disc: 1, year: 2003 };

describe('etiquetar lo descargado', () => {
  it('un M4A se etiqueta sin recodificar el audio y lleva la portada', async () => {
    const src = make('a.m4a', ['-c:a', 'aac', '-b:a', '96k']);
    const out = join(dir, 'a-tag.m4a');
    await tagFile(src, out, meta, cover);
    const info = await readTrackFile(out, 'a-tag.m4a');
    expect(info).toMatchObject({ title: 'Bring Me to Life', artist: 'Evanescence', albumArtist: 'Evanescence', album: 'Fallen', trackNo: 2, discNo: 1, year: 2003, problem: null });
    expect(info.cover?.length).toBeGreaterThan(0);
    expect(await audioHash(out)).toBe(await audioHash(src)); // mismo audio, sin pérdida extra
  });

  it('otro formato (opus) se convierte a M4A AAC', async () => {
    const src = make('b.opus', ['-c:a', 'libopus']);
    const out = join(dir, 'b.m4a');
    await tagFile(src, out, { ...meta, track: null, disc: null, year: null }, null);
    const info = await readTrackFile(out, 'b.m4a');
    expect(info).toMatchObject({ title: 'Bring Me to Life', codec: expect.stringMatching(/aac/i) });
  });
});
