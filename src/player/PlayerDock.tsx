import { useEffect, type CSSProperties } from 'react';
import { Maximize2 } from 'lucide-react';
import { usePlayer } from './store.ts';
import { Cover } from '../library/Cover.tsx';
import { Next, PlayPause, Prev, RepeatButton, ShuffleButton } from './Controls.tsx';
import { Seek } from './Seek.tsx';
import { VolumeControl } from './Volume.tsx';
import { NowPlaying } from './NowPlaying.tsx';
import { DevicesButton } from './DevicesButton.tsx';
import { RemoteBanner } from './RemoteBanner.tsx';
import { LikeButton } from '../library/LikeButton.tsx';
import { useCoverColor } from '../ui/coverColor.ts';

/**
 * Escritorio: franja de abajo en tres zonas (canción, controles con la barra, volumen).
 * Móvil: minirreproductor flotante teñido con el color de la portada, encima de la navegación.
 */
export function PlayerDock() {
  const track = usePlayer((s) => s.current);
  const pos = usePlayer((s) => s.positionMs);
  const dur = usePlayer((s) => s.durationMs);
  const expanded = usePlayer((s) => s.expanded);
  const setExpanded = usePlayer((s) => s.setExpanded);
  const notice = usePlayer((s) => s.notice);
  const setNotice = usePlayer((s) => s.patch);
  const color = useCoverColor(track?.hasCover ? track.id : null);

  useEffect(() => {
    if (!notice) return;
    const t = setTimeout(() => setNotice({ notice: null }), 4000);
    return () => clearTimeout(t);
  }, [notice, setNotice]);

  if (!track) return null;
  const pct = dur > 0 ? Math.min(100, (pos / dur) * 100) : 0;
  return (
    <>
      <section
        aria-label="Reproductor"
        style={{ '--tint': color } as CSSProperties}
        className="fixed inset-x-2 bottom-[calc(4.25rem+env(safe-area-inset-bottom))] z-30 overflow-hidden rounded-lg bg-[color-mix(in_oklab,var(--tint)_75%,var(--color-ink))] shadow-xl shadow-black/50 md:relative md:inset-auto md:col-span-2 md:overflow-visible md:rounded-none md:bg-ink md:shadow-none"
      >
        {/* Avisos y «Escuchando en…»: arriba en el móvil; en escritorio, pegados encima de la barra. */}
        <div className="md:absolute md:inset-x-0 md:bottom-full md:mx-2 md:overflow-hidden md:rounded-t-lg">
          {notice && (
            <p role="status" className="bg-orchid/25 px-4 py-2 text-sm">
              {notice}
            </p>
          )}
          <RemoteBanner />
        </div>
        <div className="flex items-center gap-2 p-2 md:grid md:h-[4.5rem] md:grid-cols-[minmax(0,1fr)_minmax(0,40rem)_minmax(0,1fr)] md:gap-4 md:px-2 md:py-0">
          <div className="flex min-w-0 flex-1 items-center gap-2 md:gap-3">
            <button type="button" onClick={() => setExpanded(true)} aria-label="Abrir reproductor" className="flex min-w-0 items-center gap-3 text-left">
              <Cover trackId={track.hasCover ? track.id : null} alt="" className="size-10 shrink-0 rounded md:size-14" />
              <span className="min-w-0">
                <span className="block truncate text-sm font-semibold md:text-[15px]">{track.title}</span>
                <span className="block truncate text-xs text-fog/70 md:text-sm md:text-haze">{track.artist}</span>
              </span>
            </button>
            <LikeButton track={track} className="size-9 md:size-8" />
          </div>

          {/* Móvil: dispositivos, reproducir y siguiente, sin círculo */}
          <div className="flex items-center md:hidden">
            <DevicesButton className="size-10" />
            <PlayPause size="plain" />
            <Next className="size-10 text-fog" />
          </div>

          {/* Escritorio: controles y barra */}
          <div className="hidden flex-col items-center gap-1 md:flex">
            <div className="flex items-center gap-4">
              <ShuffleButton className="size-8" />
              <Prev className="size-8 text-haze hover:text-fog" />
              <PlayPause size="bar" />
              <Next className="size-8 text-haze hover:text-fog" />
              <RepeatButton className="size-8" />
            </div>
            <Seek inline />
          </div>

          <div className="hidden items-center justify-end gap-2 pr-2 md:flex">
            <DevicesButton />
            <VolumeControl />
            <button type="button" onClick={() => setExpanded(true)} aria-label="Ampliar reproductor" className="grid size-8 place-items-center text-haze hover:text-fog">
              <Maximize2 className="size-4" aria-hidden />
            </button>
          </div>
        </div>
        {/* Móvil: progreso finísimo en el borde de abajo */}
        <div className="absolute inset-x-2 bottom-0 h-0.5 rounded-full bg-fog/20 md:hidden" aria-hidden>
          <div className="h-full rounded-full bg-fog" style={{ width: `${pct}%` }} />
        </div>
      </section>
      {expanded && <NowPlaying />}
    </>
  );
}
