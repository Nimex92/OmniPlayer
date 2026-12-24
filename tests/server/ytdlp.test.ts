import { mkdtempSync, readFileSync, existsSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join, resolve } from 'node:path';
import { describe, expect, it } from 'vitest';
import { makeYtdlp, YtdlpError } from '../../server/downloads/ytdlp.ts';

const FAKE = resolve('tests/fixtures/fake-ytdlp.mjs');
const setup = () => {
  const dir = mkdtempSync(join(tmpdir(), 'omni-ytdlp-'));
  process.env.FAKE_YTDLP_LOG = join(dir, 'log');
  process.env.FAKE_YTDLP_STATE = join(dir, 'state');
  return { dir, yt: makeYtdlp({ bin: FAKE }), calls: () => readFileSync(join(dir, 'log'), 'utf8').trim().split('\n').map((l) => JSON.parse(l) as string[]) };
};

describe('yt-dlp', () => {
  it('busca y devuelve los candidatos con su canal y duración', async () => {
    const { yt, calls } = setup();
    const got = await yt.search('Evanescence - Bring Me to Life');
    expect(got).toEqual([
      { id: 'live-bring-me-to-life', title: 'Evanescence - Bring Me to Life (Live)', channel: 'Evanescence', durationSec: 238 },
      { id: 'yt-bring-me-to-life', title: 'Bring Me to Life', channel: 'Evanescence - Topic', durationSec: 237 },
    ]);
    const args = calls()[0]!;
    // La búsqueda va después de «--»: un título que empiece por «-» nunca se toma como opción.
    expect(args.slice(-2)).toEqual(['--', 'ytsearch8:Evanescence - Bring Me to Life']);
  });

  it('sin resultados, lista vacía', async () => {
    expect(await setup().yt.search('Nadie - Nada')).toEqual([]);
  });

  it('descarga el audio, avisa del progreso y devuelve la ruta del archivo', async () => {
    const { yt, dir } = setup();
    const seen: number[] = [];
    const file = await yt.download('yt-bring-me-to-life', dir, (p) => seen.push(p));
    expect(file).toBe(join(dir, 'yt-bring-me-to-life.m4a'));
    expect(existsSync(file)).toBe(true);
    expect(seen).toEqual([12.5, 57, 100]);
  });

  it('puede pedir otro formato y otro nombre (el vídeo del clip sin sonido)', async () => {
    const { yt, dir, calls } = setup();
    const file = await yt.download('clip-bring-me-to-life', dir, undefined, { format: 'video', name: 'video' });
    expect(file).toBe(join(dir, 'video.mp4'));
    const args = calls()[0]!;
    expect(args[args.indexOf('-f') + 1]).toMatch(/^136\//);
    const audio = await yt.download('clip-bring-me-to-life', dir, undefined, { format: 'clip-audio', name: 'clip' });
    expect(audio).toBe(join(dir, 'clip.m4a'));
    expect(calls()[1]![calls()[1]!.indexOf('-f') + 1]).toMatch(/^140\//);
  });

  it('un ID raro se rechaza sin llamar a yt-dlp', async () => {
    const { yt, dir } = setup();
    await expect(yt.download('--exec=rm', dir)).rejects.toThrow(/no válido/);
    expect(existsSync(process.env.FAKE_YTDLP_LOG!)).toBe(false);
  });

  it('si YouTube falla, el error lo dice con un motivo legible', async () => {
    const { yt, dir } = setup();
    const err = await yt.download('roto-roto', dir).catch((e: unknown) => e);
    expect(err).toBeInstanceOf(YtdlpError);
    expect((err as Error).message).toMatch(/Sign in to confirm/);
  });

  it('actualizar llama a «-U»', async () => {
    const { yt, calls } = setup();
    await yt.update();
    expect(calls()[0]).toEqual(['-U']);
  });
});
