import { useEffect, useRef } from 'react';
import { Link } from 'react-router-dom';
import { ChevronDown } from 'lucide-react';
import { usePlayer } from './store.ts';
import { Cover } from '../library/Cover.tsx';
import { Next, PlayPause, Prev, RepeatButton, ShuffleButton } from './Controls.tsx';
import { Seek } from './Seek.tsx';
import { QualitySetting } from './QualitySetting.tsx';
import { Waves } from './Waves.tsx';
import { useCoverColor } from '../ui/coverColor.ts';

/** Reproductor a pantalla completa. */
export function NowPlaying() {
  const track = usePlayer((s) => s.current);
  const isPlaying = usePlayer((s) => s.isPlaying);
  const setExpanded = usePlayer((s) => s.setExpanded);
  const ref = useRef<HTMLDialogElement>(null);
  const color = useCoverColor(track?.hasCover ? track.id : null);

  useEffect(() => {
    const d = ref.current;
    if (d && !d.open) d.showModal();
  }, []);

  if (!track) return null;
  return (
    <dialog
      ref={ref}
      aria-label="Reproduciendo"
      onClose={() => setExpanded(false)}
      className="m-0 h-dvh max-h-none w-screen max-w-none bg-ink p-0 text-fog backdrop:bg-ink"
      style={{ backgroundImage: `linear-gradient(180deg, ${color} 0%, color-mix(in oklab, ${color} 40%, var(--color-ink)) 45%, var(--color-ink) 100%)` }}
    >
      <div className="mx-auto flex min-h-full max-w-md flex-col px-6 pt-[max(1rem,env(safe-area-inset-top))] pb-[max(1.5rem,env(safe-area-inset-bottom))]">
        <div className="flex items-center justify-between">
          <button type="button" onClick={() => ref.current?.close()} aria-label="Cerrar reproductor" className="-ml-2 rounded-full p-2 text-haze hover:text-fog">
            <ChevronDown className="size-7" aria-hidden />
          </button>
          <span className="text-sm text-haze">Reproduciendo</span>
          <span className="size-11" />
        </div>

        <div className="my-8 flex items-center justify-center gap-3">
          <div className="h-40 opacity-90">
            <Waves playing={isPlaying} />
          </div>
          <Cover trackId={track.hasCover ? track.id : null} alt={`Carátula de ${track.album}`} size={600} className="w-full max-w-72 rounded-lg shadow-[0_12px_48px_rgb(0_0_0/0.6)]" />
        </div>

        <div className="min-w-0">
          <h2 className="truncate text-2xl font-bold">{track.title}</h2>
          <p className="truncate text-haze">
            <Link to={`/artistas/${track.artistId}`} onClick={() => ref.current?.close()} className="hover:underline">
              {track.artist}
            </Link>
            {' · '}
            <Link to={`/albumes/${track.albumId}`} onClick={() => ref.current?.close()} className="hover:underline">
              {track.album}
            </Link>
          </p>
        </div>

        <div className="mt-6">
          <Seek />
        </div>

        <div className="mt-4 flex items-center justify-between">
          <ShuffleButton />
          <Prev className="size-14 text-fog" />
          <PlayPause size="lg" />
          <Next className="size-14 text-fog" />
          <RepeatButton />
        </div>

        <div className="mt-auto pt-10">
          <QualitySetting />
        </div>
      </div>
    </dialog>
  );
}
