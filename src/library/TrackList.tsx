import { Link } from 'react-router-dom';
import type { Track } from '../api/types.ts';
import { usePlayer } from '../player/store.ts';
import { formatTime } from '../ui/format.ts';
import { Cover } from './Cover.tsx';

/** Lista de canciones; al pulsar una suena esa y siguen las de después. */
export function TrackList({ tracks, showAlbum = false }: { tracks: Track[]; showAlbum?: boolean }) {
  const playList = usePlayer((s) => s.playList);
  const currentId = usePlayer((s) => s.current?.id);
  return (
    <ul aria-label="Canciones" className="flex flex-col">
      {tracks.map((t, i) => {
        const playing = t.id === currentId;
        return (
          <li key={t.id} className="flex items-center gap-1">
            <button
              type="button"
              onClick={() => playList(tracks, i)}
              aria-current={playing ? 'true' : undefined}
              className={`flex min-w-0 flex-1 items-center gap-4 rounded-xl px-3 py-2.5 text-left hover:bg-plum ${playing ? 'bg-plum' : ''}`}
            >
              {showAlbum ? (
                <Cover trackId={t.hasCover ? t.id : null} alt="" className="size-11 shrink-0 rounded-lg" />
              ) : (
                <span className={`w-6 shrink-0 text-right tabular-nums ${playing ? 'text-orchid' : 'text-haze'}`}>{t.trackNo ?? '·'}</span>
              )}
              <span className="min-w-0 flex-1">
                <span className={`block truncate font-medium ${playing ? 'text-brand' : ''}`}>{t.title}</span>
                <span className="block truncate text-sm text-haze">{showAlbum ? `${t.artist} · ${t.album}` : t.artist}</span>
              </span>
              <span className="shrink-0 text-sm tabular-nums text-haze">{formatTime(t.durationMs)}</span>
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
  );
}
