import { describe, expect, it } from 'vitest';
import type { Playback, Track } from '../../src/api/types.ts';
import { deviceLabel, isDifferent, snapshot } from '../../src/player/snapshot.ts';

const track = (id: string): Track => ({ id, title: id, artist: 'A', album: 'B', albumId: 'b', artistId: 'a', trackNo: null, discNo: null, durationMs: 1000, codec: null, bitrate: null, hasCover: false, hasVideo: false, videoOffsetMs: null });
const queue = { tracks: [track('a'), track('b'), track('c')], order: [2, 0, 1], index: 1, repeat: 'all' as const, shuffle: true };

describe('lo que se guarda para seguir por donde iba', () => {
  it('la cola, el orden, la posición redondeada y el modo', () => {
    expect(snapshot(queue, 12_345.6, 'Firefox en Linux')).toEqual({ trackIds: ['a', 'b', 'c'], order: [2, 0, 1], index: 1, positionMs: 12_345, shuffle: true, repeat: 'all', device: 'Firefox en Linux' });
  });

  it('sin cola no hay nada que guardar', () => {
    expect(snapshot(null, 0, 'x')).toBeNull();
  });

  it('una cola enorme se recorta alrededor de la que suena, sin pasar de 1000', () => {
    const tracks = Array.from({ length: 1500 }, (_, i) => track(`t${i}`));
    const big = { tracks, order: tracks.map((_, i) => i), index: 1200, repeat: 'off' as const, shuffle: false };
    const s = snapshot(big, 0, 'x')!;
    expect(s.trackIds).toHaveLength(1000);
    expect(s.trackIds[s.order[s.index]!]).toBe('t1200');
    expect(new Set(s.order).size).toBe(1000);
  });
});

describe('cuándo vale la pena recuperar lo de otro dispositivo', () => {
  const remote = (over: Partial<Playback>): Playback => ({ tracks: queue.tracks, order: [2, 0, 1], index: 1, positionMs: 10_000, shuffle: true, repeat: 'all', device: null, updatedAt: 1, ...over });

  it('si no hay nada local, siempre', () => {
    expect(isDifferent(null, 0, remote({}))).toBe(true);
  });

  it('si es la misma canción y casi el mismo segundo, no', () => {
    expect(isDifferent(queue, 11_500, remote({}))).toBe(false);
  });

  it('si suena otra canción o el segundo difiere bastante, sí', () => {
    expect(isDifferent(queue, 10_000, remote({ index: 2 }))).toBe(true);
    expect(isDifferent(queue, 40_000, remote({}))).toBe(true);
  });
});

describe('nombre del dispositivo', () => {
  it('navegador y sistema en palabras', () => {
    expect(deviceLabel('Mozilla/5.0 (X11; Linux x86_64; rv:133.0) Gecko/20100101 Firefox/133.0')).toBe('Firefox en Linux');
    expect(deviceLabel('Mozilla/5.0 (iPhone; CPU iPhone OS 18_1 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.1 Mobile/15E148 Safari/604.1')).toBe('Safari en iPhone');
    expect(deviceLabel('Mozilla/5.0 (Linux; Android 15; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36')).toBe('Chrome en Android');
    expect(deviceLabel('Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36 Edg/131.0.0.0')).toBe('Edge en Windows');
  });
});
