import { useEffect } from 'react';
import { usePlayer } from './store.ts';
import { Cover } from '../library/Cover.tsx';
import { Next, PlayPause, Prev } from './Controls.tsx';
import { Seek } from './Seek.tsx';
import { NowPlaying } from './NowPlaying.tsx';

/** Minirreproductor fijo abajo (encima de la navegación en el móvil). */
export function PlayerDock() {
  const track = usePlayer((s) => s.current);
  const pos = usePlayer((s) => s.positionMs);
  const dur = usePlayer((s) => s.durationMs);
  const expanded = usePlayer((s) => s.expanded);
  const setExpanded = usePlayer((s) => s.setExpanded);
  const notice = usePlayer((s) => s.notice);
  const setNotice = usePlayer((s) => s.patch);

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
        className="fixed inset-x-2 bottom-[calc(4rem+env(safe-area-inset-bottom))] z-30 overflow-hidden rounded-2xl border border-line/70 bg-plum/95 shadow-2xl shadow-black/40 backdrop-blur md:inset-x-0 md:bottom-0 md:rounded-none md:border-x-0 md:border-b-0"
      >
        {notice && (
          <p role="status" className="bg-orchid/20 px-4 py-2 text-sm">
            {notice}
          </p>
        )}
        {/* Móvil: progreso fino arriba */}
        <div className="h-0.5 bg-line md:hidden" aria-hidden>
          <div className="bg-brand h-full" style={{ width: `${pct}%` }} />
        </div>
        <div className="flex items-center gap-3 p-2 md:grid md:grid-cols-[1fr_minmax(0,32rem)_1fr] md:px-6 md:py-3">
          <button type="button" onClick={() => setExpanded(true)} aria-label="Abrir reproductor" className="flex min-w-0 flex-1 items-center gap-3 text-left">
            <Cover trackId={track.hasCover ? track.id : null} alt="" className="size-12 shrink-0 rounded-lg" />
            <span className="min-w-0">
              <span className="block truncate font-semibold">{track.title}</span>
              <span className="block truncate text-sm text-haze">{track.artist}</span>
            </span>
          </button>
          <div className="flex items-center gap-1 md:flex-col md:gap-1">
            <div className="flex items-center gap-1 md:gap-3">
              <Prev className="hidden size-11 md:grid" />
              <PlayPause />
              <Next />
            </div>
            <div className="hidden w-full md:block">
              <Seek />
            </div>
          </div>
          <span className="hidden md:block" />
        </div>
      </section>
      {expanded && <NowPlaying />}
    </>
  );
}
