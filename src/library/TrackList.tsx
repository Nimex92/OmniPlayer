import { Link } from 'react-router-dom';
import { Clock3, Play } from 'lucide-react';
import type { Track } from '../api/types.ts';
import { usePlayer } from '../player/store.ts';
import { formatTime } from '../ui/format.ts';
import { Cover } from './Cover.tsx';

/** Tres barras que bailan junto a la canción que suena (quietas en pausa). */
export function Equalizer({ playing }: { playing: boolean }) {
  return (
    <span className={`eq ${playing ? 'is-playing' : ''}`} aria-hidden>
      <i />
      <i />
      <i />
    </span>
  );
}

/**
 * Tabla de canciones; al pulsar una suena esa y siguen las de después.
 * En un álbum: número, título con artista y duración. En la búsqueda (showAlbum): carátula y columna de álbum.
 * `showCover`: número y además carátula (populares de un artista). `compact`: sin fila de cabecera.
 */
export function TrackList({ tracks, showAlbum = false, showCover = false, compact = false }: { tracks: Track[]; showAlbum?: boolean; showCover?: boolean; compact?: boolean }) {
  const playList = usePlayer((s) => s.playList);
  const currentId = usePlayer((s) => s.current?.id);
  const isPlaying = usePlayer((s) => s.isPlaying);
  const cols = showAlbum ? 'grid-cols-[minmax(0,1fr)_auto] md:grid-cols-[minmax(0,5fr)_minmax(0,3fr)_4rem]' : 'grid-cols-[1.75rem_minmax(0,1fr)_auto] md:grid-cols-[2rem_minmax(0,1fr)_4rem]';
  return (
    <div>
      <div aria-hidden className={`mb-2 ${compact ? 'hidden!' : ''} hidden items-center gap-4 border-b border-line px-4 pb-2 text-sm text-haze md:grid ${cols}`}>
        {!showAlbum && <span className="text-right">#</span>}
        <span>Título</span>
        {showAlbum && <span>Álbum</span>}
        <Clock3 className="size-4 justify-self-end" />
      </div>
      <ul aria-label="Canciones" className="flex flex-col">
        {tracks.map((t, i) => {
          const current = t.id === currentId;
          return (
            <li key={t.id}>
              <button
                type="button"
                onClick={() => playList(tracks, i)}
                aria-current={current ? 'true' : undefined}
                className={`group grid w-full items-center gap-4 rounded-md px-2 py-2 text-left transition-colors hover:bg-fog/8 focus-visible:bg-fog/8 md:px-4 ${cols} ${current ? 'bg-fog/5' : ''}`}
              >
                {!showAlbum && (
                  <span className="grid h-5 place-items-center justify-self-end text-haze tabular-nums">
                    {current ? (
                      <Equalizer playing={isPlaying} />
                    ) : (
                      <>
                        <span className="group-hover:hidden">{showCover ? i + 1 : (t.trackNo ?? i + 1)}</span>
                        <Play className="hidden size-4 fill-fog text-fog group-hover:block" aria-hidden />
                      </>
                    )}
                  </span>
                )}
                <span className="flex min-w-0 items-center gap-3">
                  {showCover && <Cover trackId={t.hasCover ? t.id : null} alt="" className="size-10 shrink-0 rounded" />}
                  {showAlbum && (
                    <span className="relative shrink-0">
                      <Cover trackId={t.hasCover ? t.id : null} alt="" className="size-11 rounded" />
                      <span className="absolute inset-0 hidden place-items-center rounded bg-black/50 group-hover:grid">
                        <Play className="size-4 fill-fog text-fog" aria-hidden />
                      </span>
                    </span>
                  )}
                  <span className="min-w-0">
                    <span className={`block truncate font-medium ${current ? 'text-lilac' : 'text-fog'}`}>{t.title}</span>
                    <span className="block truncate text-sm text-haze group-hover:text-fog/90">
                      {t.artist}
                      {showAlbum && <span className="md:hidden">, {t.album}</span>}
                    </span>
                  </span>
                </span>
                {showAlbum && <span className="hidden truncate text-sm text-haze group-hover:text-fog/90 md:block">{t.album}</span>}
                <span className="justify-self-end text-sm text-haze tabular-nums">{formatTime(t.durationMs)}</span>
              </button>
              {showAlbum && (
                <Link to={`/albumes/${t.albumId}`} className="sr-only focus:not-sr-only">
                  Ir al álbum {t.album}
                </Link>
              )}
            </li>
          );
        })}
      </ul>
    </div>
  );
}
