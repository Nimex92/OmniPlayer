import type { Track } from '../api/types.ts';

/** Cola de reproducción, como datos puros: `order` son índices de `tracks` y `index` la posición en `order`. */
export interface Queue {
  tracks: Track[];
  order: number[];
  index: number;
  repeat: 'off' | 'all' | 'one';
  shuffle: boolean;
}

type Rng = () => number;

const identity = (n: number) => Array.from({ length: n }, (_, i) => i);

function shuffled(items: number[], rng: Rng): number[] {
  const a = [...items];
  for (let i = a.length - 1; i > 0; i--) {
    const j = Math.floor(rng() * (i + 1));
    [a[i], a[j]] = [a[j]!, a[i]!];
  }
  return a;
}

export function createQueue(tracks: Track[], start = 0, opts: { shuffle?: boolean; rng?: Rng } = {}): Queue {
  const base: Queue = { tracks, order: identity(tracks.length), index: Math.min(Math.max(start, 0), Math.max(tracks.length - 1, 0)), repeat: 'off', shuffle: false };
  if (!opts.shuffle) return base;
  return { ...base, order: shuffled(base.order, opts.rng ?? Math.random), index: 0, shuffle: true };
}

export const currentTrack = (q: Queue): Track | null => q.tracks[q.order[q.index] ?? -1] ?? null;

/** Siguiente canción, o `null` si se acabó la cola. */
export function next(q: Queue): Queue | null {
  if (q.repeat === 'one') return { ...q };
  if (q.index + 1 < q.order.length) return { ...q, index: q.index + 1 };
  return q.repeat === 'all' && q.order.length ? { ...q, index: 0 } : null;
}

/** Pasados 3 s, vuelve al principio de la misma; antes, a la anterior (o a la misma si es la primera). */
export function prev(q: Queue, positionMs: number): Queue {
  if (positionMs > 3000 || q.index === 0) return { ...q };
  return { ...q, index: q.index - 1 };
}

export function toggleShuffle(q: Queue, rng: Rng = Math.random): Queue {
  const cur = q.order[q.index] ?? 0;
  if (q.shuffle) return { ...q, shuffle: false, order: identity(q.tracks.length), index: cur };
  const rest = shuffled(identity(q.tracks.length).filter((i) => i !== cur), rng);
  return { ...q, shuffle: true, order: [cur, ...rest], index: 0 };
}

export function cycleRepeat(q: Queue): Queue {
  const nextMode = { off: 'all', all: 'one', one: 'off' } as const;
  return { ...q, repeat: nextMode[q.repeat] };
}

/** «Siguiente» a mano: salta aunque esté en «repetir una» (y la conserva); en la última vuelve a la primera. */
export function manualNext(q: Queue): Queue {
  const n = next({ ...q, repeat: q.repeat === 'one' ? 'off' : q.repeat });
  return { ...(n ?? { ...q, index: 0 }), repeat: q.repeat };
}
