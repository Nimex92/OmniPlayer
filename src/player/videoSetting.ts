import { create } from 'zustand';

/** «Videoclips» en este dispositivo (por defecto, sí). Apagado, nunca se pide un vídeo. */
const KEY = 'omniplayer:videoclips';
export const useVideoSetting = create<{ on: boolean; set: (on: boolean) => void }>((set) => ({
  on: typeof localStorage === 'undefined' || localStorage.getItem(KEY) !== 'no',
  set: (on) => {
    localStorage.setItem(KEY, on ? 'si' : 'no');
    set({ on });
  },
}));
