import { Link } from 'react-router-dom';
import { Clock3, Play } from 'lucide-react';
import type { PlaylistDetail, Track } from '../api/types.ts';
import { usePlayer, type PlaySource } from '../player/store.ts';
import { formatTime } from '../ui/format.ts';
import { Cover } from './Cover.tsx';
import { LikeButton } from './LikeButton.tsx';
import { TrackMenu } from './TrackMenu.tsx';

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
 * En un álbum: número, título con artista y duración. En la búsqueda y las listas (showAlbum): carátula y columna de álbum.
 * `showCover`: número y además carátula (populares de un artista). `compact`: sin fila de cabecera.
 * `playlist`: la lista a la que pertenecen, para poder ordenar y quitar desde el menú de cada canción.
 *
 * Cada fila es un botón que la ocupa entera por debajo (reproducir) y, encima, el corazón y el «⋯».
 */
export function TrackList({
  tracks,
  showAlbum = false,
  showCover = false,
  compact = false,
  playlist,
  source,
}: {
  tracks: Track[];
  showAlbum?: boolean;
  showCover?: boolean;
  compact?: boolean;
  playlist?: PlaylistDetail;
  /** Para que la vista ampliada diga desde dónde suena. */
  source?: PlaySource;
}) {
  const playList = usePlayer((s) => s.playList);
  const currentId = usePlayer((s) => s.current?.id);
  const isPlaying = usePlayer((s) => s.isPlaying);
  const numbered = !showAlbum || !!playlist;
  const cols = showAlbum
    ? `${numbered ? 'grid-cols-[minmax(0,1fr)_auto] md:grid-cols-[2rem_minmax(0,5fr)_minmax(0,3fr)_7.5rem]' : 'grid-cols-[minmax(0,1fr)_auto] md:grid-cols-[minmax(0,5fr)_minmax(0,3fr)_7.5rem]'}`
    : 'grid-cols-[1.75rem_minmax(0,1fr)_auto] md:grid-cols-[2rem_minmax(0,1fr)_7.5rem]';
  return (
    <div>
      <div aria-hidden className={`mb-2 ${compact ? 'hidden!' : ''} hidden items-center gap-4 border-b border-line px-4 pb-2 text-sm text-haze md:grid ${cols}`}>
        {numbered && <span className="text-right">#</span>}
        <span>Título</span>
        {showAlbum && <span>Álbum</span>}
        <Clock3 className="mr-10 size-4 justify-self-end" />
      </div>
      <ul aria-label="Canciones" className="flex flex-col">
        {tracks.map((t, i) => {
          const current = t.id === currentId;
          return (
            <li
              key={playlist ? playlist.entries[i]!.id : `${t.id}-${i}`}
              className={`group relative grid items-center gap-4 rounded-md px-2 py-2 transition-colors hover:bg-fog/8 has-[button:focus-visible]:bg-fog/8 md:px-4 ${cols} ${current ? 'bg-fog/5' : ''}`}
            >
              <button
                type="button"
                onClick={() => playList(tracks, i, { source })}
                aria-current={current ? 'true' : undefined}
                aria-label={`${t.title}, ${t.artist}`}
                className="absolute inset-0 rounded-md focus-visible:outline-2 focus-visible:outline-orchid"
              />
              {numbered && (
                <span className={`pointer-events-none grid h-5 place-items-center justify-self-end text-haze tabular-nums ${showAlbum ? 'hidden md:grid' : ''}`}>
                  {current ? (
                    <Equalizer playing={isPlaying} />
                  ) : (
                    <>
                      <span className="group-hover:hidden">{showCover || playlist ? i + 1 : (t.trackNo ?? i + 1)}</span>
                      <Play className="hidden size-4 fill-fog text-fog group-hover:block" aria-hidden />
                    </>
                  )}
                </span>
              )}
              <span className="pointer-events-none flex min-w-0 items-center gap-3">
                {showCover && <Cover trackId={t.hasCover ? t.id : null} alt="" className="size-10 shrink-0 rounded" />}
                {showAlbum && (
                  <span className="relative shrink-0">
                    <Cover trackId={t.hasCover ? t.id : null} alt="" className="size-11 rounded" />
                    {!numbered && (
                      <span className="absolute inset-0 hidden place-items-center rounded bg-black/50 group-hover:grid">
                        <Play className="size-4 fill-fog text-fog" aria-hidden />
                      </span>
                    )}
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
              {showAlbum && (
                <Link to={`/albumes/${t.albumId}`} tabIndex={-1} className="relative hidden w-fit max-w-full truncate text-sm text-haze group-hover:text-fog/90 hover:underline md:block">
                  {t.album}
                </Link>
              )}
              <span className="relative flex items-center justify-self-end gap-1 md:gap-2">
                <LikeButton track={t} quiet className="hidden size-8 md:grid" />
                <span className="pointer-events-none hidden w-10 text-right text-sm text-haze tabular-nums md:block">{formatTime(t.durationMs)}</span>
                <TrackMenu track={t} inPlaylist={playlist ? { playlist, index: i } : undefined} className="md:opacity-0 md:group-hover:opacity-100 md:focus-visible:opacity-100 md:aria-expanded:opacity-100" />
              </span>
            </li>
          );
        })}
      </ul>
    </div>
  );
}
