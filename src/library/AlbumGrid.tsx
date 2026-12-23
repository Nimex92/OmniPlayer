import type { Album } from '../api/types.ts';
import { AlbumCard } from './Cards.tsx';

/** Cuadrícula de álbumes (la lista completa y la discografía de un artista). */
export function AlbumGrid({ albums, showArtist = true }: { albums: Album[]; showArtist?: boolean }) {
  return (
    <ul aria-label="Álbumes" className="grid grid-cols-2 gap-x-3 gap-y-4 sm:grid-cols-3 md:-mx-3 md:grid-cols-[repeat(auto-fill,minmax(11rem,1fr))] md:gap-0">
      {albums.map((a) => (
        <li key={a.id}>
          <AlbumCard album={a} subtitle={showArtist ? a.artist : [a.year, 'Álbum'].filter(Boolean).join(' • ')} />
        </li>
      ))}
    </ul>
  );
}
