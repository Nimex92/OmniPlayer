import { Link } from 'react-router-dom';
import type { Album } from '../api/types.ts';
import { Cover } from './Cover.tsx';

export function AlbumGrid({ albums, showArtist = true }: { albums: Album[]; showArtist?: boolean }) {
  return (
    <ul aria-label="Álbumes" className="grid grid-cols-2 gap-x-4 gap-y-6 sm:grid-cols-3 lg:grid-cols-4 xl:grid-cols-5">
      {albums.map((a) => (
        <li key={a.id}>
          <Link to={`/albumes/${a.id}`} className="group block">
            <Cover trackId={a.coverTrackId} alt={`Carátula de ${a.title}`} className="w-full rounded-xl shadow-lg shadow-black/30 transition group-hover:brightness-110" />
            <span className="mt-2 block truncate font-semibold">{a.title}</span>
            <span className="block truncate text-sm text-haze">
              {showArtist ? a.artist : (a.year ?? '')}
            </span>
          </Link>
        </li>
      ))}
    </ul>
  );
}
