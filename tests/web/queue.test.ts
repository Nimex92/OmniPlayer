import { describe, expect, it } from 'vitest';
import type { Track } from '../../src/api/types.ts';
import { createQueue, currentTrack, cycleRepeat, next, prev, toggleShuffle } from '../../src/player/queue.ts';

const tr = (id: string): Track => ({ id, title: id, artist: '', album: '', albumId: '', artistId: '', trackNo: null, discNo: null, durationMs: 1000, codec: null, bitrate: null, hasCover: false, hasVideo: false, videoOffsetMs: null });
const tracks = ['a', 'b', 'c', 'd'].map(tr);
/** Aleatorio determinista para los tests. */
const seq = (...values: number[]) => {
  let i = 0;
  return () => values[i++ % values.length]!;
};

describe('cola de reproducción', () => {
  it('empieza en la canción pedida', () => {
    expect(currentTrack(createQueue(tracks, 2))?.id).toBe('c');
  });

  it('next al final con repetir desactivado termina', () => {
    expect(next(createQueue(tracks, 3))).toBeNull();
  });

  it('next al final con repetir todo vuelve al principio', () => {
    const q = cycleRepeat(createQueue(tracks, 3));
    expect(q.repeat).toBe('all');
    expect(currentTrack(next(q)!)?.id).toBe('a');
  });

  it('repetir una repite la misma', () => {
    const q = cycleRepeat(cycleRepeat(createQueue(tracks, 1)));
    expect(q.repeat).toBe('one');
    expect(currentTrack(next(q)!)?.id).toBe('b');
    expect(cycleRepeat(q).repeat).toBe('off');
  });

  it('prev pasados 3 s vuelve al inicio de la misma; antes, a la anterior', () => {
    const q = createQueue(tracks, 2);
    expect(currentTrack(prev(q, 5000))?.id).toBe('c');
    expect(currentTrack(prev(q, 1000))?.id).toBe('b');
    expect(currentTrack(prev(createQueue(tracks, 0), 1000))?.id).toBe('a');
  });

  it('aleatorio pone primero la actual y recorre todas', () => {
    const q = toggleShuffle(createQueue(tracks, 2), seq(0.1, 0.9, 0.5));
    expect(q.shuffle).toBe(true);
    expect(currentTrack(q)?.id).toBe('c');
    expect(q.order.toSorted()).toEqual([0, 1, 2, 3]);
    const ids = [currentTrack(q)!.id];
    let cur: typeof q | null = q;
    while ((cur = next(cur))) ids.push(currentTrack(cur)!.id);
    expect(ids.toSorted()).toEqual(['a', 'b', 'c', 'd']);
  });

  it('quitar aleatorio conserva la canción actual', () => {
    let q = toggleShuffle(createQueue(tracks, 0), seq(0.7, 0.2, 0.4));
    q = next(q)!;
    const id = currentTrack(q)!.id;
    const plain = toggleShuffle(q);
    expect(plain.shuffle).toBe(false);
    expect(currentTrack(plain)?.id).toBe(id);
    expect(plain.order).toEqual([0, 1, 2, 3]);
  });

  it('crear la cola en aleatorio desde el principio', () => {
    const q = createQueue(tracks, 0, { shuffle: true, rng: seq(0.3) });
    expect(q.shuffle).toBe(true);
    expect(q.order.toSorted()).toEqual([0, 1, 2, 3]);
  });
});

describe('siguiente a mano', () => {
  it('conserva «repetir una» y en la última vuelve a la primera', async () => {
    const { manualNext } = await import('../../src/player/queue.ts');
    const three = [1, 2, 3].map((n) => ({ id: `t${n}` }) as never);
    const q = { ...createQueue(three, 0), repeat: 'one' as const };
    const n = manualNext(q);
    expect(n.index).toBe(1);
    expect(n.repeat).toBe('one');
    expect(manualNext({ ...n, index: 2 }).index).toBe(0);
  });
});
