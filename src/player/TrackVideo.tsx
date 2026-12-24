import { useEffect, useRef, useState } from 'react';
import type { Track } from '../api/types.ts';
import { engine } from './audio.ts';
import { usePlayer } from './store.ts';
import { useVideoSetting } from './videoSetting.ts';
import { offsetAt } from '../api/videoSync.ts';
import { Cover } from '../library/Cover.tsx';

/** Desvío máximo entre el vídeo y la música antes de recolocarlo. */
const MAX_DRIFT_S = 0.3;
/** Opaco en el borde de arriba y cada vez más transparente hasta desaparecer del todo abajo, donde están los controles. */
const FADE = 'linear-gradient(to bottom, black 0%, transparent 100%)';

/**
 * El videoclip de la canción (sin sonido) de fondo en la parte de arriba del reproductor en grande, a todo lo ancho y
 * difuminándose hacia abajo. Va sincronizado con el audio: momento del clip = momento de la canción + desfase de ese
 * tramo. Mientras no le toca (intro de la canción, o el clip ya acabó) se ve la portada en su lugar, igual de fundida. Solo existe con el reproductor en grande abierto, así que no gasta datos si no se ve.
 */
export function TrackVideo({ track }: { track: Track }) {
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

  // La pausa se nota al momento, sin esperar al siguiente tic.
  useEffect(() => {
    const v = ref.current;
    if (v && !isPlaying) v.pause();
  }, [isPlaying]);

  if (!show) return null;
  return (
    <div className="pointer-events-none absolute inset-0">
      <div
        className={`absolute inset-x-0 top-0 h-[68dvh] transition-opacity duration-700 md:h-dvh ${visible ? 'invisible opacity-0' : 'opacity-100'}`}
        style={{ maskImage: FADE, WebkitMaskImage: FADE }}
      >
        <Cover trackId={track.hasCover ? track.id : null} alt={`Carátula de ${track.album}`} size={600} className="size-full aspect-auto!" />
      </div>
      <video
        ref={ref}
        key={track.id}
        src={`/api/v1/tracks/${track.id}/video`}
        aria-label={`Videoclip de ${track.title}`}
        muted
        playsInline
        preload="auto"
        disablePictureInPicture
        aria-hidden={!visible}
        className={`absolute inset-x-0 top-0 h-[68dvh] w-full object-cover transition-opacity duration-700 md:h-dvh ${visible ? 'opacity-100' : 'opacity-0'}`}
        style={{ maskImage: FADE, WebkitMaskImage: FADE }}
      />
      {/* Que se lean la cabecera (arriba) y, en escritorio, los controles (en el centro; en el móvil van abajo, ya sin vídeo). */}
      <div className="absolute inset-x-0 top-0 h-32 bg-gradient-to-b from-black/55 to-transparent" />
      <div
        className="absolute inset-x-0 top-0 hidden h-dvh md:block"
        style={{ background: 'radial-gradient(ellipse 75% 40% at 50% 50%, color-mix(in oklab, var(--color-ink) 70%, transparent) 0%, transparent 100%)' }}
      />
    </div>
  );
}
