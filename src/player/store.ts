import { create } from 'zustand';
import type { Track } from '../api/types.ts';
import { createQueue, currentTrack, cycleRepeat, next as nextInQueue, prev as prevInQueue, toggleShuffle, type Queue } from './queue.ts';
import { engine } from './audio.ts';

export type Quality = 'auto' | 'original' | 'light';
const QUALITY_KEY = 'op.quality';

const readQuality = (): Quality => {
  const v = typeof localStorage !== 'undefined' ? localStorage.getItem(QUALITY_KEY) : null;
  return v === 'original' || v === 'light' ? v : 'auto';
};

export interface PlayerState {
  queue: Queue | null;
  current: Track | null;
  isPlaying: boolean;
  positionMs: number;
  durationMs: number;
  quality: Quality;
  expanded: boolean;
  notice: string | null;
  playList: (tracks: Track[], startIndex?: number, opts?: { shuffle?: boolean }) => void;
  toggle: () => void;
  next: () => void;
  prev: () => void;
  seek: (ms: number) => void;
  setQuality: (q: Quality) => void;
  toggleShuffle: () => void;
  cycleRepeat: () => void;
  setExpanded: (v: boolean) => void;
  /** Uso interno del motor de audio. */
  patch: (patch: Partial<PlayerState>) => void;
  /** Al acabar una canción: la siguiente, o parar al final de la cola. */
  onEnded: () => void;
}

export const usePlayer = create<PlayerState>((set, get) => {
  /** Pone una cola y carga su canción actual. */
  const go = (queue: Queue | null, autoplay = true) => {
    const track = queue ? currentTrack(queue) : null;
    set({ queue, current: track, positionMs: 0, durationMs: track?.durationMs ?? 0 });
    if (track) engine.load(track, get().quality, autoplay);
    else engine.stop();
  };

  return {
    queue: null,
    current: null,
    isPlaying: false,
    positionMs: 0,
    durationMs: 0,
    quality: readQuality(),
    expanded: false,
    notice: null,

    playList: (tracks, startIndex = 0, opts = {}) => {
      if (!tracks.length) return;
      go(createQueue(tracks, startIndex, { shuffle: opts.shuffle }));
    },
    toggle: () => (get().isPlaying ? engine.pause() : engine.play()),
    next: () => {
      const q = get().queue;
      if (!q) return;
      engine.finishPlay(false);
      // «Siguiente» a mano en la última canción vuelve a la primera (sin repetir una).
      const n = nextInQueue({ ...q, repeat: q.repeat === 'one' ? 'off' : q.repeat }) ?? { ...q, index: 0 };
      go(n);
    },
    prev: () => {
      const q = get().queue;
      if (!q) return;
      const p = prevInQueue(q, engine.positionMs());
      if (p.index === q.index) return engine.seek(0);
      engine.finishPlay(false);
      go(p);
    },
    seek: (ms) => engine.seek(ms),
    setQuality: (quality) => {
      localStorage.setItem(QUALITY_KEY, quality);
      set({ quality }); // se aplica desde la siguiente canción, sin cortar la actual
    },
    toggleShuffle: () => {
      const q = get().queue;
      if (q) set({ queue: toggleShuffle(q) });
    },
    cycleRepeat: () => {
      const q = get().queue;
      if (q) set({ queue: cycleRepeat(q) });
    },
    setExpanded: (expanded) => set({ expanded }),
    patch: (patch) => set(patch),
    onEnded: () => {
      const q = get().queue;
      const n = q ? nextInQueue(q) : null;
      if (n) go(n);
      else set({ isPlaying: false, positionMs: 0 });
    },
  };
});
