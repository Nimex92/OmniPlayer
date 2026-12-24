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
import { LikeButton } from '../library/LikeButton.tsx';
import { TrackVideo } from './TrackVideo.tsx';
import { VideoSetting } from './VideoSetting.tsx';
import { useVideoSetting } from './videoSetting.ts';
import { DevicesButton } from './DevicesButton.tsx';
import { RemoteBanner } from './RemoteBanner.tsx';

/**
 * Reproductor a pantalla completa, teñido con el color de la portada.
 * Móvil: portada a todo lo ancho y los controles debajo. Escritorio: portada grande a la izquierda y controles a la derecha.
 */
export function NowPlaying() {
  const track = usePlayer((s) => s.current);
  const source = usePlayer((s) => s.source);
  const isPlaying = usePlayer((s) => s.isPlaying);
  const setExpanded = usePlayer((s) => s.setExpanded);
  const ref = useRef<HTMLDialogElement>(null);
  const color = useCoverColor(track?.hasCover ? track.id : null);
  const videoOn = useVideoSetting((s) => s.on);

  useEffect(() => {
    const d = ref.current;
    if (d && !d.open) d.showModal();
  }, []);

  if (!track) return null;
  const close = () => ref.current?.close();
  // Con videoclip, el vídeo (o la portada mientras no le toca) va de fondo; los controles, abajo en el móvil y al
  // centro de la pantalla en escritorio.
  const withClip = videoOn && track.hasVideo;

  const header = (
    <header className="grid grid-cols-[2.75rem_minmax(0,1fr)_2.75rem] items-center">
      <button type="button" onClick={close} aria-label="Cerrar reproductor" className="-ml-2 grid size-11 place-items-center rounded-full text-fog/80 transition hover:scale-105 hover:text-fog">
        <ChevronDown className="size-7" aria-hidden />
      </button>
      <Link to={source?.to ?? `/albumes/${track.albumId}`} onClick={close} className="min-w-0 text-center hover:underline">
        <span className="flex items-center justify-center gap-1.5 text-[11px] font-semibold tracking-wide text-fog/70">
          <span className="h-3.5">
            <Waves playing={isPlaying} />
          </span>
          Reproduciendo desde {source?.label ?? 'el álbum'}
        </span>
        <span className="block truncate text-sm font-bold">{source?.name ?? track.album}</span>
      </Link>
    </header>
  );
  const banner = <RemoteBanner className="mt-3 rounded-md" />;

  const controls = (
    <div className="flex flex-col">
      <div className="flex items-center gap-3">
        <div className="min-w-0 flex-1">
          <h2 className="truncate font-display text-2xl font-bold md:text-4xl md:leading-tight">{track.title}</h2>
          <p className="truncate text-fog/70 md:text-lg">
            <Link to={`/artistas/${track.artistId}`} onClick={close} className="hover:text-fog hover:underline">
              {track.artist}
            </Link>
          </p>
        </div>
        <LikeButton track={track} className="size-11" />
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
    </div>
  );

  const settings = (
    <div className="flex flex-col gap-3">
      <div className="flex justify-end">
        <DevicesButton withLabel className="" />
      </div>
      <QualitySetting />
      <VideoSetting />
    </div>
  );

  return (
    <dialog
      ref={ref}
      aria-label="Reproduciendo"
      onClose={() => setExpanded(false)}
      className="relative m-0 h-dvh max-h-none w-screen max-w-none overflow-y-auto bg-ink p-0 text-fog backdrop:bg-ink"
      style={{ backgroundImage: `linear-gradient(180deg, ${color} 0%, color-mix(in oklab, ${color} 40%, var(--color-ink)) 50%, var(--color-ink) 100%)` }}
    >
      {withClip ? (
        <>
          <TrackVideo track={track} />
          <div className="relative">
            <div className="absolute inset-x-0 top-0 z-10 mx-auto max-w-md px-6 pt-[max(1rem,env(safe-area-inset-top))] md:max-w-5xl md:px-10">
              {header}
              {banner}
            </div>
            {/* La primera pantalla entera, con los controles abajo (móvil) o en su centro (escritorio); los ajustes, debajo. */}
            <div className="flex h-dvh items-end justify-center px-6 pb-[max(2rem,env(safe-area-inset-bottom))] md:items-center md:pb-0">
              <div className="w-full max-w-md md:max-w-lg">{controls}</div>
            </div>
            <div className="mx-auto max-w-md px-6 pb-[max(1.5rem,env(safe-area-inset-bottom))] md:max-w-lg">{settings}</div>
          </div>
        </>
      ) : (
        <div className="mx-auto flex min-h-full max-w-md flex-col px-6 pt-[max(1rem,env(safe-area-inset-top))] pb-[max(1.5rem,env(safe-area-inset-bottom))] md:max-w-5xl md:px-10">
          {header}
          {banner}
          <div className="flex flex-1 flex-col md:grid md:grid-cols-[minmax(0,1fr)_minmax(0,24rem)] md:items-center md:gap-12">
            <div className="my-8 md:my-10">
              <Cover
                trackId={track.hasCover ? track.id : null}
                alt={`Carátula de ${track.album}`}
                size={600}
                className="mx-auto w-full max-w-[min(100%,58vh)] rounded-lg shadow-[0_16px_56px_rgb(0_0_0/0.6)]"
              />
            </div>
            <div className="flex flex-col">
              {controls}
              <div className="mt-auto pt-10 md:mt-10 md:pt-0">{settings}</div>
            </div>
          </div>
        </div>
      )}
    </dialog>
  );
}
