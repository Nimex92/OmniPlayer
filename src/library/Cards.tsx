import type { ReactNode } from 'react';
import { Link } from 'react-router-dom';
import { Play } from 'lucide-react';
import type { Album, Artist, Person, Playlist } from '../api/types.ts';
import { usePlayer } from '../player/store.ts';
import { tracksOfAlbums } from './queries.ts';
import { Avatar } from '../ui/Avatar.tsx';
import { Cover } from './Cover.tsx';
import { PlaylistCover } from './PlaylistCover.tsx';
import { plural } from '../ui/format.ts';

/** Tarjeta de álbum: portada, título y una línea debajo. Al pasar el ratón, ▶ lo pone a sonar sin abrirlo. */
export function AlbumCard({ album: a, subtitle }: { album: Album; subtitle?: string }) {
  const playList = usePlayer((s) => s.playList);
  return (
    <div className="group rounded-md transition-colors md:p-3 md:hover:bg-plum-2 md:focus-within:bg-plum-2">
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
        <span className="block truncate text-sm text-haze">{subtitle ?? a.artist}</span>
      </Link>
    </div>
  );
}

/** Tarjeta de artista: foto redonda (la portada de uno de sus álbumes), nombre y «Artista». */
export function ArtistCard({ artist: a, subtitle = 'Artista' }: { artist: Artist; subtitle?: string }) {
  return (
    <Link to={`/artistas/${a.id}`} className="block rounded-md transition-colors md:p-3 md:hover:bg-plum-2">
      <Cover trackId={a.coverTrackId} alt="" className="w-full rounded-full shadow-[0_8px_24px_rgb(0_0_0/0.45)]" />
      <span className="mt-2 block truncate font-semibold">{a.name}</span>
      <span className="block truncate text-sm text-haze">{subtitle}</span>
    </Link>
  );
}

/** Tarjeta de persona: foto redonda (o su inicial), nombre y «Perfil». */
export function PersonCard({ person, to }: { person: Person; to: string }) {
  return (
    <Link to={to} className="block rounded-md transition-colors md:p-3 md:hover:bg-plum-2">
      <Avatar person={person} className="aspect-square w-full text-5xl shadow-[0_8px_24px_rgb(0_0_0/0.45)]" />
      <span className="mt-2 block truncate font-semibold">{person.name}</span>
      <span className="block truncate text-sm text-haze">Perfil</span>
    </Link>
  );
}

/** Tarjeta de lista: mosaico de portadas, nombre y «de <nombre>» (o el número de canciones). */
export function PlaylistCard({ playlist: p, showOwner = false }: { playlist: Playlist; showOwner?: boolean }) {
  return (
    <Link to={`/listas/${p.id}`} className="block rounded-md transition-colors md:p-3 md:hover:bg-plum-2">
      <PlaylistCover trackIds={p.coverTrackIds} className="w-full rounded-md shadow-[0_8px_24px_rgb(0_0_0/0.45)]" />
      <span className="mt-2 block truncate font-semibold">{p.name}</span>
      <span className="block truncate text-sm text-haze">{showOwner ? `de ${p.owner.name}` : plural(p.trackCount, 'canción', 'canciones')}</span>
    </Link>
  );
}

/**
 * Estantería: título (que lleva a la lista completa), «Mostrar todo» y una sola fila de tarjetas.
 * En el móvil la fila se desliza de lado; en escritorio caben las que quepan y el resto queda en «Mostrar todo».
 */
export function Shelf({ title, to, label, children }: { title: string; to?: string; label: string; children: ReactNode[] }) {
  if (!children.length) return null;
  return (
    <section className="mb-8">
      <div className="mb-2 flex items-baseline justify-between gap-4">
        <h2 className="text-2xl font-bold">{to ? <Link to={to} className="hover:underline">{title}</Link> : title}</h2>
        {to && (
          <Link to={to} className="shrink-0 text-sm font-semibold text-haze hover:text-fog hover:underline">
            Mostrar todo
          </Link>
        )}
      </div>
      <ul
        aria-label={label}
        className="-mx-5 flex snap-x scroll-px-5 gap-3 overflow-x-auto px-5 pb-2 [scrollbar-width:none] md:mx-[-0.75rem] md:grid md:auto-rows-[0] md:grid-cols-[repeat(auto-fill,minmax(11rem,1fr))] md:grid-rows-[auto] md:gap-0 md:overflow-hidden md:px-0 md:pb-0"
      >
        {children.map((child, i) => (
          <li key={i} className="w-36 shrink-0 snap-start md:w-auto">
            {child}
          </li>
        ))}
      </ul>
    </section>
  );
}
