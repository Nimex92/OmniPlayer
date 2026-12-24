import { describe, expect, it } from 'vitest';
import { pickVideo, type Candidate } from '../../server/downloads/pick.ts';

const want = { title: 'Numb', artist: 'Linkin Park', durationSec: 187 };
const v = (id: string, title: string, channel: string, durationSec: number | null): Candidate => ({ id, title, channel, durationSec });

describe('elegir el vídeo de YouTube', () => {
  it('prefiere el audio oficial («- Topic») con la duración buena', () => {
    const got = pickVideo(want, [
      v('a', 'Linkin Park - Numb (Official Music Video)', 'Linkin Park', 207), // el videoclip dura más
      v('b', 'Numb', 'Linkin Park - Topic', 186),
      v('c', 'Numb - Linkin Park (lyrics)', 'Letras', 187),
    ]);
    expect(got.id).toBe('b');
  });

  it('descarta directos, karaokes y versiones aunque la duración cuadre', () => {
    const got = pickVideo(want, [
      v('live', 'Linkin Park - Numb (Live in Texas)', 'Linkin Park', 188),
      v('kar', 'Numb - Karaoke version', 'Sing King', 187),
      v('cov', 'Numb cover', 'Alguien', 187),
      v('ok', 'Linkin Park - Numb [Official Audio]', 'Linkin Park', 189),
    ]);
    expect(got.id).toBe('ok');
  });

  it('pero si lo pedido es un directo, el directo vale', () => {
    const got = pickVideo({ title: 'Numb (Live)', artist: 'Linkin Park', durationSec: 190 }, [v('live', 'Linkin Park - Numb (Live)', 'Linkin Park', 191), v('studio', 'Numb', 'Linkin Park - Topic', 186)]);
    expect(got.id).toBe('live');
  });

  it('sin ninguno a ±7 s, falla con un motivo claro en vez de bajar cualquier cosa', () => {
    expect(() => pickVideo(want, [v('x', 'Numb', 'Linkin Park - Topic', 230), v('y', 'Numb', 'Otro', null)])).toThrow(/No he encontrado en YouTube/);
    expect(() => pickVideo(want, [])).toThrow(/No he encontrado en YouTube/);
  });

  it('a igualdad de puntos, la duración más parecida', () => {
    const got = pickVideo(want, [v('lejos', 'Linkin Park - Numb', 'Música', 193), v('cerca', 'Linkin Park - Numb', 'Música', 188)]);
    expect(got.id).toBe('cerca');
  });

  it('el canal VEVO o con el nombre del artista cuenta como oficial; mayúsculas y acentos dan igual', () => {
    const got = pickVideo({ title: 'Canción', artist: 'Ñandú', durationSec: 200 }, [v('fan', 'ÑANDÚ - CANCIÓN', 'Fans', 200), v('vevo', 'Ñandú - Canción', 'NanduVEVO', 201)]);
    expect(got.id).toBe('vevo');
  });

  it('si solo hay versiones (karaoke, directo…), falla antes que bajar una', () => {
    expect(() => pickVideo(want, [v('kar', 'Numb - Karaoke', 'Sing King', 187), v('live', 'Numb (Live)', 'Linkin Park', 188)])).toThrow(/solo he encontrado .*versiones/);
  });
});

describe('elegir el videoclip', async () => {
  const { pickClips } = await import('../../server/downloads/pick.ts');
  it('el clip oficial primero; letras, visualizer y directos fuera; duración de −5 a +90 s', () => {
    const got = pickClips(want, [
      v('lyric', 'Linkin Park - Numb (Lyrics)', 'Letras', 187),
      v('visu', 'Numb (Official Visualizer)', 'Linkin Park', 187),
      v('live', 'Numb (Live Official Video)', 'Linkin Park', 190),
      v('largo', 'Numb (Official Video)', 'Linkin Park', 187 + 120),
      v('corto', 'Numb (Official Video)', 'Linkin Park', 170),
      v('clip', 'Linkin Park - Numb (Official Music Video)', 'Linkin Park', 208),
      v('vevo', 'Numb', 'LinkinParkVEVO', 189),
    ]);
    expect(got.map((c) => c.id)).toEqual(['clip', 'vevo']);
  });

  it('como mucho tres candidatos; ninguno si no hay nada que valga', () => {
    const many = Array.from({ length: 6 }, (_, i) => v(`c${i}`, 'Numb (Official Video)', 'Linkin Park', 190 + i));
    expect(pickClips(want, many)).toHaveLength(3);
    expect(pickClips(want, [v('x', 'Otra cosa', 'Nadie', 187)])).toEqual([]);
  });
});
