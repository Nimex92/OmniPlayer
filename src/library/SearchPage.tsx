import { useEffect, useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { Search } from 'lucide-react';
import { useSearch } from './queries.ts';
import { AlbumGrid } from './AlbumGrid.tsx';
import { TrackList } from './TrackList.tsx';
import { Cover } from './Cover.tsx';
import { Problem } from '../ui/States.tsx';

export function SearchPage() {
  const [params, setParams] = useSearchParams();
  const [text, setText] = useState(params.get('q') ?? '');
  const [q, setQ] = useState(text);

  // Busca 250 ms después de la última tecla, y deja la búsqueda en la URL para poder volver.
  useEffect(() => {
    const t = setTimeout(() => {
      setQ(text.trim());
      setParams(text.trim() ? { q: text.trim() } : {}, { replace: true });
    }, 250);
    return () => clearTimeout(t);
  }, [text, setParams]);

  const r = useSearch(q);
  const empty = r.data && !r.data.artists.length && !r.data.albums.length && !r.data.tracks.length;
  return (
    <section>
      <h1 className="mt-2 mb-6 text-3xl font-bold md:mt-6 md:text-4xl">Buscar</h1>
      <div className="relative mb-8 max-w-xl">
        <Search className="pointer-events-none absolute top-1/2 left-4 size-5 -translate-y-1/2 text-haze" aria-hidden />
        <input
          type="search"
          aria-label="Buscar"
          placeholder="Canción, artista o álbum"
          value={text}
          onChange={(e) => setText(e.target.value)}
          autoFocus
          className="w-full rounded-full border border-line bg-plum-2 py-3 pr-4 pl-12 text-fog placeholder:text-haze/70 focus:border-orchid focus:outline-none"
        />
      </div>
      {r.isError && <Problem error={r.error} />}
      {q && empty && <p className="text-haze">No hay nada con «{q}» en la biblioteca.</p>}
      {q && r.data && !empty && (
        <div className="flex flex-col gap-10">
          {r.data.artists.length > 0 && (
            <div>
              <h2 className="mb-3 text-xl font-bold">Artistas</h2>
              <ul aria-label="Artistas" className="flex flex-wrap gap-3">
                {r.data.artists.map((a) => (
                  <li key={a.id}>
                    <Link to={`/artistas/${a.id}`} className="flex items-center gap-3 rounded-full bg-plum-2 py-1.5 pr-5 pl-1.5 hover:bg-plum-3">
                      <Cover trackId={a.coverTrackId} alt="" className="size-10 rounded-full" />
                      <span className="font-semibold">{a.name}</span>
                    </Link>
                  </li>
                ))}
              </ul>
            </div>
          )}
          {r.data.tracks.length > 0 && (
            <div>
              <h2 className="mb-3 text-xl font-bold">Canciones</h2>
              <TrackList tracks={r.data.tracks} showAlbum />
            </div>
          )}
          {r.data.albums.length > 0 && (
            <div>
              <h2 className="mb-3 text-xl font-bold">Álbumes</h2>
              <AlbumGrid albums={r.data.albums} />
            </div>
          )}
        </div>
      )}
    </section>
  );
}
