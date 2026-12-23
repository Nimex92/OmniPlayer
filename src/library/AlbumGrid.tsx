import { Link } from 'react-router-dom';
import { Play } from 'lucide-react';
import type { Album } from '../api/types.ts';
import { usePlayer } from '../player/store.ts';
import { tracksOfAlbums } from './queries.ts';
import { Cover } from './Cover.tsx';

/** Cuadrícula de álbumes. Al pasar el ratón aparece ▶ sobre la portada, que lo pone a sonar sin abrirlo. */
export function AlbumGrid({ albums, showArtist = true }: { albums: Album[]; showArtist?: boolean }) {
  const playList = usePlayer((s) => s.playList);
  return (
    <ul aria-label="Álbumes" className="grid grid-cols-2 gap-x-3 gap-y-4 sm:grid-cols-3 md:-mx-3 md:gap-x-1 md:gap-y-1 lg:grid-cols-4 xl:grid-cols-5 2xl:grid-cols-6">
      {albums.map((a) => (
        <li key={a.id} className="group rounded-md transition-colors md:p-3 md:hover:bg-plum-2 md:focus-within:bg-plum-2">
          <div className="relative">
            {/* La portada también lleva al álbum, pero para teclado y lectores basta con el enlace del título. */}
            <Link to={`/albumes/${a.id}`} tabIndex={-1} aria-hidden className="block">
              <Cover trackId={a.coverTrackId} alt="" className="w-full rounded-md shadow-[0_8px_24px_rgb(0_0_0/0.45)]" />
            </Link>
            <button
              type="button"
              aria-label={`Reproducir ${a.title}`}
              onClick={async () => playList(await tracksOfAlbums([a]), 0)}
              className="bg-brand absolute right-2 bottom-2 hidden size-12 translate-y-2 place-items-center rounded-full text-white opacity-0 shadow-lg shadow-black/50 transition group-hover:translate-y-0 group-hover:opacity-100 hover:scale-105 focus-visible:translate-y-0 focus-visible:opacity-100 md:grid"
            >
              <Play className="size-5 translate-x-px fill-current" aria-hidden />
            </button>
          </div>
          <Link to={`/albumes/${a.id}`} className="block">
            <span className="mt-2 block truncate font-semibold">{a.title}</span>
            <span className="block truncate text-sm text-haze">{showArtist ? a.artist : (a.year ?? '')}</span>
          </Link>
        </li>
      ))}
    </ul>
  );
}
