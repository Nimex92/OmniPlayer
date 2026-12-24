import { useEffect, useRef, useState, type ReactNode } from 'react';
import type { Track } from '../api/types.ts';
import { engine } from './audio.ts';
import { usePlayer } from './store.ts';
import { useVideoSetting } from './videoSetting.ts';
import { offsetAt } from '../api/videoSync.ts';

/** Desvío máximo entre el vídeo y la música antes de recolocarlo. */
const MAX_DRIFT_S = 0.3;

/**
 * El videoclip de la canción (sin sonido), sincronizado con el audio: momento del clip = momento de la canción +
 * desfase de ese tramo (cambia si el clip tiene imágenes añadidas: entonces salta por encima de ellas). Mientras no le toca (intro de la canción, o el clip ya acabó) se ve la portada (`fallback`).
 * Solo existe con el reproductor en grande abierto, así que no gasta datos si no se ve.
 */
export function TrackVideo({ track, fallback }: { track: Track; fallback: ReactNode }) {
  const on = useVideoSetting((s) => s.on);
  const isPlaying = usePlayer((s) => s.isPlaying);
  const ref = useRef<HTMLVideoElement>(null);
  const [visible, setVisible] = useState(false);
  const show = on && track.hasVideo;

  useEffect(() => {
    setVisible(false);
    if (!show) return;
    const tick = () => {
      const v = ref.current;
      if (!v || v.readyState < 1) return;
      const pos = engine.positionMs();
      const target = (pos + offsetAt(track.videoSync ?? [], pos)) / 1000;
      const inRange = target >= 0 && target < v.duration - 0.1;
      setVisible(inRange);
      if (!inRange) {
        if (!v.paused) v.pause();
        return;
      }
      if (Math.abs(v.currentTime - target) > MAX_DRIFT_S) v.currentTime = target;
      const playing = usePlayer.getState().isPlaying;
      if (playing && v.paused) void v.play().catch(() => {});
      else if (!playing && !v.paused) v.pause();
    };
    const timer = setInterval(tick, 250);
    tick();
    return () => clearInterval(timer);
  }, [show, track.id, track.videoSync]);

  // Pausa y saltos se notan al momento, sin esperar al siguiente tic.
  useEffect(() => {
    const v = ref.current;
    if (v && !isPlaying) v.pause();
  }, [isPlaying]);

  if (!show) return <>{fallback}</>;
  return (
    <div className="relative">
      <div className={visible ? 'invisible' : ''}>{fallback}</div>
      <video
        ref={ref}
        key={track.id}
        src={`/api/v1/tracks/${track.id}/video`}
        aria-label={`Videoclip de ${track.title}`}
        aria-hidden={!visible}
        muted
        playsInline
        preload="auto"
        disablePictureInPicture
        className={`absolute inset-0 m-auto max-h-full w-full rounded-lg bg-black object-contain shadow-[0_16px_56px_rgb(0_0_0/0.6)] transition-opacity duration-300 ${visible ? 'opacity-100' : 'pointer-events-none opacity-0'}`}
      />
    </div>
  );
}
