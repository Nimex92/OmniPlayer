import { create } from 'zustand';
import type { Track } from '../api/types.ts';

/** Estado del reproductor (se completa en la tarea 9). */
export interface PlayerState {
  current: Track | null;
  playList: (tracks: Track[], startIndex?: number, opts?: { shuffle?: boolean }) => void;
}

export const usePlayer = create<PlayerState>((set) => ({
  current: null,
  playList: (tracks, startIndex = 0) => set({ current: tracks[startIndex] ?? null }),
}));
