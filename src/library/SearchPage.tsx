import { Link, useSearchParams } from 'react-router-dom';
import { Play } from 'lucide-react';
import { useRecentlyAdded, useSearch, tracksOfAlbums } from './queries.ts';
import { AlbumCard, ArtistCard, Shelf } from './Cards.tsx';
import { TrackList } from './TrackList.tsx';
import { Cover } from './Cover.tsx';
import { Problem } from '../ui/States.tsx';
import { SearchBox } from '../ui/SearchBox.tsx';
import { usePlayer } from '../player/store.ts';
import type { Album, Artist } from '../api/types.ts';
import { useSession } from '../auth/useSession.ts';
import { useStopPreviewOnLeave } from '../player/preview.ts';
import { ExternalTrackList } from './ExternalTracks.tsx';
import { useExternalSearch } from './downloads.ts';

/** Canciones de Deezer que no tienes. Si Deezer falla o no hay nada, la sección no sale. */
function OutsideResults({ q }: { q: string }) {
  const r = useExternalSearch(q);
  const admin = useSession().user?.role === 'admin';
  useStopPreviewOnLeave();
  if (!r.data?.length) return null;
  return (
    <div>
      <h2 className="text-2xl font-bold">Fuera de tu biblioteca</h2>
      <p className="mt-1 mb-3 text-sm text-haze">{admin ? 'Dale al play y se descarga a tu biblioteca.' : 'Escucha 30 segundos de cada una.'}</p>
      <ExternalTrackList label="Canciones fuera de tu biblioteca" tracks={r.data.slice(0, 10)} showArtist />
    </div>
  );
}

/** «Resultado principal»: el artista (o el álbum) que mejor encaja, en grande. */
function TopResult({ artist, album }: { artist?: Artist; album?: Album }) {
  const playList = usePlayer((s) => s.playList);
  const to = artist ? `/artistas/${artist.id}` : `/albumes/${album!.id}`;
  const name = artist ? artist.name : album!.title;
  return (
    <div className="group relative rounded-lg bg-plum-2 p-5 transition-colors hover:bg-plum-3">
      <Link to={to} className="block">
        <Cover trackId={artist ? artist.coverTrackId : album!.coverTrackId} alt="" className={`size-24 shadow-[0_8px_24px_rgb(0_0_0/0.5)] ${artist ? 'rounded-full' : 'rounded-md'}`} />
        <span className="mt-5 block truncate font-display text-3xl font-bold">{name}</span>
        <span className="mt-1 block text-sm text-haze">
          {artist ? 'Artista' : <>Álbum • <span className="text-fog">{album!.artist}</span></>}
        </span>
      </Link>
      {album && !artist && (
        <button
          type="button"
          aria-label={`Reproducir ${album.title}`}
          onClick={async () => playList(await tracksOfAlbums([album]), 0)}
          className="bg-brand absolute right-5 bottom-5 hidden size-12 place-items-center rounded-full text-white opacity-0 shadow-lg shadow-black/50 transition group-hover:opacity-100 hover:scale-105 focus-visible:opacity-100 md:grid"
        >
          <Play className="size-5 translate-x-px fill-current" aria-hidden />
        </button>
      )}
    </div>
  );
}

export function SearchPage() {
  const [params] = useSearchParams();
  const q = (params.get('q') ?? '').trim();
  const r = useSearch(q);
  const added = useRecentlyAdded(12);
  const empty = r.data && !r.data.artists.length && !r.data.albums.length && !r.data.tracks.length;
  const top = r.data && (r.data.artists[0] ? { artist: r.data.artists[0] } : r.data.albums[0] ? { album: r.data.albums[0] } : null);
  return (
    <section>
      {/* En el móvil el buscador va aquí; en escritorio está en la barra de arriba. */}
      <div className="md:hidden">
        <h1 className="mt-2 mb-4 text-3xl font-bold">Buscar</h1>
        <SearchBox className="mb-8" focusOnSearch />
      </div>
      <h1 className="sr-only max-md:hidden">Buscar</h1>

      {r.isError && <Problem error={r.error} />}
      {!q && (
        <div className="md:mt-4">
          <Shelf title="Añadidos hace poco" label="Añadidos hace poco">
            {(added.data ?? []).map((a) => (
              <AlbumCard key={a.id} album={a} />
            ))}
          </Shelf>
        </div>
      )}
      {q && empty && <p className="mt-4 mb-8 text-haze">No hay nada con «{q}» en la biblioteca.</p>}
      {q && r.data && !empty && (
        <div className="flex flex-col gap-8 md:mt-4">
          <div className="grid gap-6 lg:grid-cols-[minmax(0,2fr)_minmax(0,3fr)]">
            {top && (
              <div>
                <h2 className="mb-3 text-2xl font-bold">Resultado principal</h2>
                <TopResult {...top} />
              </div>
            )}
            {r.data.tracks.length > 0 && (
              <div className="min-w-0">
                <h2 className="mb-3 text-2xl font-bold">Canciones</h2>
                <TrackList tracks={r.data.tracks.slice(0, top ? 4 : 20)} showAlbum compact />
              </div>
            )}
          </div>
          {r.data.artists.length > 0 && (
            <Shelf title="Artistas" label="Artistas">
              {r.data.artists.map((a) => (
                <ArtistCard key={a.id} artist={a} />
              ))}
            </Shelf>
          )}
          {r.data.albums.length > 0 && (
            <Shelf title="Álbumes" label="Álbumes">
              {r.data.albums.map((a) => (
                <AlbumCard key={a.id} album={a} subtitle={[a.year, a.artist].filter(Boolean).join(' • ')} />
              ))}
            </Shelf>
          )}
          {top && r.data.tracks.length > 4 && (
            <div>
              <h2 className="mb-3 text-2xl font-bold">Todas las canciones</h2>
              <TrackList tracks={r.data.tracks} showAlbum />
            </div>
          )}
        </div>
      )}
      {q && r.data && (
        <div className={empty ? '' : 'mt-10'}>
          <OutsideResults q={q} />
        </div>
      )}
    </section>
  );
}
