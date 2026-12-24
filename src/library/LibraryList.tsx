import { useState } from 'react';
import { NavLink, useNavigate } from 'react-router-dom';
import { Plus } from 'lucide-react';
import { useAlbumList, useArtists } from './queries.ts';
import { useLikedIds, usePlaylistActions, usePlaylists, useSavedPlaylists } from './mine.ts';
import { Cover } from './Cover.tsx';
import { LikedCover, PlaylistCover } from './PlaylistCover.tsx';
import { Chip } from '../ui/Field.tsx';
import { toast } from '../ui/Toast.tsx';
import { plural } from '../ui/format.ts';

type Filter = 'all' | 'playlists' | 'artists' | 'albums';
const collator = new Intl.Collator('es', { sensitivity: 'base', numeric: true });

/** «+» de «Tu biblioteca»: crea «Mi lista n.º N» y la abre. */
export function CreatePlaylistButton({ className = '' }: { className?: string }) {
  const actions = usePlaylistActions();
  const navigate = useNavigate();
  return (
    <button
      type="button"
      aria-label="Crear lista"
      title="Crear lista"
      onClick={async () => {
        try {
          const p = await actions.create();
          navigate(`/listas/${p.id}`);
        } catch (e) {
          toast((e as Error).message);
        }
      }}
      className={`grid size-8 place-items-center rounded-full bg-plum-2 text-haze transition hover:scale-105 hover:bg-plum-3 hover:text-fog ${className}`}
    >
      <Plus className="size-5" aria-hidden />
    </button>
  );
}

/**
 * «Tu biblioteca»: arriba «Tus me gusta» y tus listas (las últimas tocadas primero); debajo, artistas (foto redonda)
 * y álbumes (portada cuadrada) mezclados en orden alfabético. Con filtros. En la barra lateral de escritorio y como
 * página propia en el móvil.
 */
export function LibraryList({ compact = false }: { compact?: boolean }) {
  const [filter, setFilter] = useState<Filter>('all');
  const artists = useArtists();
  const albums = useAlbumList();
  const lists = usePlaylists();
  const likes = useLikedIds();
  const saved = useSavedPlaylists();
  const show = (f: Filter) => filter === 'all' || filter === f;

  const mine = show('playlists')
    ? [
          { key: 'liked', to: '/me-gusta', name: 'Tus me gusta', sub: `Lista • ${plural(likes.data?.size ?? 0, 'canción', 'canciones')}`, cover: <LikedCover className="size-12 shrink-0 rounded" /> },
          ...(lists.data ?? []).map((p) => ({
            key: `pl-${p.id}`,
            to: `/listas/${p.id}`,
            name: p.name,
            sub: `Lista • ${plural(p.trackCount, 'canción', 'canciones')}`,
            cover: <PlaylistCover trackIds={p.coverTrackIds} className="size-12 shrink-0 rounded" />,
          })),
          ...(saved.data ?? []).map((p) => ({
            key: `sv-${p.id}`,
            to: `/listas/${p.id}`,
            name: p.name,
            sub: `Lista • de ${p.owner.name}`,
            cover: <PlaylistCover trackIds={p.coverTrackIds} className="size-12 shrink-0 rounded" />,
          })),
      ]
    : [];
  const library = [
    ...(show('artists')
      ? (artists.data ?? []).map((a) => ({ key: `ar-${a.id}`, to: `/artistas/${a.id}`, name: a.name, sub: 'Artista', cover: <Cover trackId={a.coverTrackId} alt="" className="size-12 shrink-0 rounded-full" /> }))
      : []),
    ...(show('albums')
      ? (albums.data ?? []).map((a) => ({ key: `al-${a.id}`, to: `/albumes/${a.id}`, name: a.title, sub: `Álbum • ${a.artist}`, cover: <Cover trackId={a.coverTrackId} alt="" className="size-12 shrink-0 rounded" /> }))
      : []),
  ].toSorted((x, y) => collator.compare(x.name, y.name));

  const chip = (value: Filter, label: string) => (
    <Chip pressed={filter === value} onClick={() => setFilter(filter === value ? 'all' : value)}>
      {label}
    </Chip>
  );

  return (
    <div className="flex min-h-0 flex-1 flex-col">
      <div className={`flex flex-wrap gap-2 ${compact ? 'px-3' : ''} pb-3`}>
        {chip('playlists', 'Listas')}
        {chip('artists', 'Artistas')}
        {chip('albums', 'Álbumes')}
      </div>
      <ul aria-label="Tu biblioteca" className={`flex min-h-0 flex-1 flex-col overflow-y-auto ${compact ? 'px-1.5' : '-mx-2'}`}>
        {[...mine, ...library].map((it) => (
          <li key={it.key}>
            <NavLink
              to={it.to}
              className={({ isActive }) => `flex items-center gap-3 rounded-md p-2 transition-colors hover:bg-plum-2 ${isActive ? 'bg-plum-3' : ''}`}
            >
              {it.cover}
              <span className="min-w-0">
                <span className="block truncate font-medium">{it.name}</span>
                <span className="block truncate text-sm text-haze">{it.sub}</span>
              </span>
            </NavLink>
          </li>
        ))}
      </ul>
    </div>
  );
}

/** Página «Tu biblioteca» (móvil). */
export function LibraryPage() {
  return (
    <section className="flex flex-col">
      <div className="mt-2 mb-4 flex items-center justify-between gap-4">
        <h1 className="text-3xl font-bold">Tu biblioteca</h1>
        <CreatePlaylistButton className="size-10" />
      </div>
      <LibraryList />
    </section>
  );
}
