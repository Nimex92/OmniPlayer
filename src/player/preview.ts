import { useEffect } from 'react';
import { create } from 'zustand';
import { previewUrl } from '../library/recs.ts';
import { toast } from '../ui/Toast.tsx';
import { usePlayer } from './store.ts';

/**
 * Fragmentos de 30 s de la música de fuera. Van aparte del reproductor principal: no tocan la cola, no cuentan como
 * escucha ni se guardan en «seguir por donde iba». Al escuchar uno se pausa lo que suena; si vuelve a sonar algo, se para.
 */
export const usePreview = create<{ id: number | null; playing: boolean }>(() => ({ id: null, playing: false }));

let audio: HTMLAudioElement | null = null;
const set = (s: Partial<{ id: number | null; playing: boolean }>) => usePreview.setState(s);

function element(): HTMLAudioElement {
  if (!audio) {
    audio = new Audio();
    audio.preload = 'none';
    // Los avisos llegan después: al cambiar de fragmento, el «pause» del anterior no debe parar el nuevo.
    const stopped = () => audio?.paused && set({ playing: false });
    audio.addEventListener('pause', stopped);
    audio.addEventListener('ended', stopped);
    audio.addEventListener('playing', () => set({ playing: true }));
    usePlayer.subscribe((s, prev) => {
      if (s.isPlaying && !prev.isPlaying) stopPreview();
    });
  }
  return audio;
}

export function togglePreview(deezerTrackId: number) {
  const a = element();
  const { id, playing } = usePreview.getState();
  if (id === deezerTrackId && playing) return a.pause();
  const main = usePlayer.getState();
  if (main.isPlaying) main.toggle();
  if (id !== deezerTrackId) a.src = previewUrl(deezerTrackId);
  set({ id: deezerTrackId, playing: true });
  a.play().catch(() => {
    set({ playing: false });
    toast('No se ha podido escuchar el fragmento.');
  });
}

export function stopPreview() {
  audio?.pause();
  set({ playing: false });
}

/** Para el fragmento al salir de la página. */
export const useStopPreviewOnLeave = () => useEffect(() => stopPreview, []);
