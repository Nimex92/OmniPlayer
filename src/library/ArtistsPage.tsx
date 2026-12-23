import { Link } from 'react-router-dom';
import { useArtists } from './queries.ts';
import { Cover } from './Cover.tsx';
import { plural } from '../ui/format.ts';
import { Loading, Problem } from '../ui/States.tsx';

export function ArtistsPage() {
  const q = useArtists();
  return (
    <section>
      <h1 className="mt-2 mb-6 text-3xl font-bold md:mt-6 md:text-4xl">Artistas</h1>
      {q.isPending && <Loading />}
      {q.isError && <Problem error={q.error} />}
      {/* Móvil: lista con foto redonda. Escritorio: tarjetas como las de los álbumes. */}
      <ul aria-label="Artistas" className="flex flex-col gap-1 sm:grid sm:grid-cols-3 sm:gap-1 md:-mx-3 lg:grid-cols-4 xl:grid-cols-5 2xl:grid-cols-6">
        {q.data?.map((a) => (
          <li key={a.id}>
            <Link to={`/artistas/${a.id}`} className="flex items-center gap-4 rounded-md p-2 transition-colors hover:bg-plum-2 sm:flex-col sm:items-stretch sm:gap-0 sm:p-3">
              <Cover trackId={a.coverTrackId} alt="" className="size-16 shrink-0 rounded-full sm:size-auto sm:w-full sm:shadow-[0_8px_24px_rgb(0_0_0/0.45)]" />
              <span className="min-w-0 sm:mt-3">
                <span className="block truncate font-semibold">{a.name}</span>
                <span className="block truncate text-sm text-haze">
                  {plural(a.albumCount, 'álbum', 'álbumes')}, {plural(a.trackCount, 'canción', 'canciones')}
                </span>
              </span>
            </Link>
          </li>
        ))}
      </ul>
    </section>
  );
}
