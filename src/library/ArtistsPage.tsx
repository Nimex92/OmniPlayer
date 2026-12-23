import { Link } from 'react-router-dom';
import { useArtists } from './queries.ts';
import { Cover } from './Cover.tsx';
import { plural } from '../ui/format.ts';
import { Loading, Problem } from '../ui/States.tsx';

export function ArtistsPage() {
  const q = useArtists();
  return (
    <section>
      <h1 className="mb-6 text-3xl font-bold md:text-4xl">Artistas</h1>
      {q.isPending && <Loading />}
      {q.isError && <Problem error={q.error} />}
      <ul aria-label="Artistas" className="grid gap-2 sm:grid-cols-2 xl:grid-cols-3">
        {q.data?.map((a) => (
          <li key={a.id}>
            <Link to={`/artistas/${a.id}`} className="flex items-center gap-4 rounded-2xl p-2 hover:bg-plum">
              <Cover trackId={a.coverTrackId} alt="" className="size-16 shrink-0 rounded-full" />
              <span className="min-w-0">
                <span className="block truncate font-semibold">{a.name}</span>
                <span className="block text-sm text-haze">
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
