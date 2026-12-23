import { useState } from 'react';
import { NavLink } from 'react-router-dom';
import { useAlbumList, useArtists } from './queries.ts';
import { Cover } from './Cover.tsx';

type Filter = 'all' | 'artists' | 'albums';
const collator = new Intl.Collator('es', { sensitivity: 'base', numeric: true });

/**
 * «Tu biblioteca»: artistas (foto redonda) y álbumes (portada cuadrada) mezclados en orden alfabético,
 * con filtros. Va en la barra lateral de escritorio y como página propia en el móvil.
 */
export function LibraryList({ compact = false }: { compact?: boolean }) {
  const [filter, setFilter] = useState<Filter>('all');
  const artists = useArtists();
  const albums = useAlbumList();
  const items = [
    ...(filter !== 'albums' ? (artists.data ?? []).map((a) => ({ key: `ar-${a.id}`, to: `/artistas/${a.id}`, name: a.name, sub: 'Artista', cover: a.coverTrackId, round: true })) : []),
    ...(filter !== 'artists'
      ? (albums.data ?? []).map((a) => ({ key: `al-${a.id}`, to: `/albumes/${a.id}`, name: a.title, sub: `Álbum • ${a.artist}`, cover: a.coverTrackId, round: false }))
      : []),
  ].toSorted((x, y) => collator.compare(x.name, y.name));

  const chip = (value: Filter, label: string) => (
    <button
      type="button"
      aria-pressed={filter === value}
      onClick={() => setFilter(filter === value ? 'all' : value)}
      className={`rounded-full px-3 py-1.5 text-sm font-medium transition-colors ${filter === value ? 'bg-fog text-ink' : 'bg-plum-2 text-fog hover:bg-plum-3'}`}
    >
      {label}
    </button>
  );

  return (
    <div className="flex min-h-0 flex-1 flex-col">
      <div className={`flex gap-2 ${compact ? 'px-3' : ''} pb-3`}>
        {chip('artists', 'Artistas')}
        {chip('albums', 'Álbumes')}
      </div>
      <ul aria-label="Tu biblioteca" className={`flex min-h-0 flex-1 flex-col overflow-y-auto ${compact ? 'px-1.5' : '-mx-2'}`}>
        {items.map((it) => (
          <li key={it.key}>
            <NavLink
              to={it.to}
              className={({ isActive }) => `flex items-center gap-3 rounded-md p-2 transition-colors hover:bg-plum-2 ${isActive ? 'bg-plum-3' : ''}`}
            >
              <Cover trackId={it.cover} alt="" className={`size-12 shrink-0 ${it.round ? 'rounded-full' : 'rounded'}`} />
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
      <h1 className="mt-2 mb-4 text-3xl font-bold">Tu biblioteca</h1>
      <LibraryList />
    </section>
  );
}
