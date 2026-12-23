import { Link } from 'react-router-dom';
import { Play } from 'lucide-react';
import type { Album } from '../api/types.ts';
import { useSession } from '../auth/useSession.ts';
import { usePlayer } from '../player/store.ts';
import { useAlbumList, useArtists, useMyRecent, useRecentlyAdded, tracksOfAlbums } from './queries.ts';
import { AlbumCard, ArtistCard, Shelf } from './Cards.tsx';
import { CollectionCard, ExternalArtistCard } from './RecsCards.tsx';
import { MixCover, TopCover, mainArtists } from './PlaylistCover.tsx';
import { useDiscover, useMix, useRecommendations, useTopTracks } from './recs.ts';
import { MIX_SOURCE } from './MixPage.tsx';
import { Cover } from './Cover.tsx';
import { Loading, Problem } from '../ui/States.tsx';

const greeting = (h = new Date().getHours()) => (h < 6 ? 'Buenas noches' : h < 14 ? 'Buenos días' : h < 21 ? 'Buenas tardes' : 'Buenas noches');

/** Acceso rápido: portada pequeña y título en una pastilla; ▶ aparece al pasar el ratón. */
function QuickTile({ album: a }: { album: Album }) {
  const playList = usePlayer((s) => s.playList);
  return (
    <div className="group relative flex h-14 items-center overflow-hidden rounded-md bg-fog/8 transition-colors hover:bg-fog/16 md:h-16">
      <Link to={`/albumes/${a.id}`} className="flex min-w-0 flex-1 items-center gap-3 self-stretch pr-2 md:pr-14">
        <Cover trackId={a.coverTrackId} alt="" className="aspect-square h-full shrink-0 shadow-[4px_0_12px_rgb(0_0_0/0.35)]" />
        <span className="line-clamp-2 text-sm font-bold md:text-base">{a.title}</span>
      </Link>
      <button
        type="button"
        aria-label={`Reproducir ${a.title}`}
        onClick={async () => playList(await tracksOfAlbums([a]), 0)}
        className="bg-brand absolute right-2 hidden size-9 place-items-center rounded-full text-white opacity-0 shadow-lg shadow-black/50 transition group-hover:opacity-100 hover:scale-105 focus-visible:opacity-100 md:grid"
      >
        <Play className="size-4 translate-x-px fill-current" aria-hidden />
      </button>
    </div>
  );
}

export function HomePage() {
  const { user } = useSession();
  const mine = useMyRecent();
  const added = useRecentlyAdded(12);
  const artists = useArtists();
  const albums = useAlbumList(500);
  const mix = useMix();
  const top = useTopTracks('30d');
  const recs = useRecommendations();
  const discover = useDiscover();
  const playList = usePlayer((s) => s.playList);

  // Los accesos rápidos son lo último escuchado, completado con lo último añadido hasta llegar a 8.
  const quick = [...(mine.data ?? []), ...(added.data ?? [])].filter((a, i, all) => all.findIndex((b) => b.id === a.id) === i).slice(0, 8);
  // Una tanda de artistas y álbumes que cambia cada día, para no ver siempre los mismos por orden alfabético.
  const day = Math.floor(Date.now() / 86_400_000);
  const rotate = <T,>(list: T[], n: number) => (list.length ? Array.from({ length: Math.min(n, list.length) }, (_, i) => list[(day * 7 + i) % list.length]!) : []);

  const error = added.error ?? artists.error ?? albums.error;
  if (error) return <Problem error={error} />;
  if (added.isPending) return <Loading />;
  if (!added.data?.length) return <p className="mt-6 text-haze">Todavía no hay música. Cuando el servidor termine de leer la biblioteca aparecerá aquí.</p>;

  return (
    <section>
      <h1 className="mt-2 mb-5 text-2xl font-bold md:mt-4 md:text-3xl">
        {greeting()}
        {user?.name ? `, ${user.name}` : ''}
      </h1>
      <ul aria-label="Accesos rápidos" className="mb-10 grid grid-cols-2 gap-2 lg:grid-cols-4">
        {quick.map((a) => (
          <li key={a.id}>
            <QuickTile album={a} />
          </li>
        ))}
      </ul>
      <Shelf title="Hecho para ti" label="Hecho para ti">
        {[
          mix.data && mix.data.tracks.length > 0 && (
            <CollectionCard
              key="mix"
              to="/mix"
              title="Tu mix del día"
              subtitle={mainArtists(mix.data.tracks)}
              cover={<MixCover tracks={mix.data.tracks} className="w-full" />}
              onPlay={() => playList(mix.data.tracks, 0, { source: MIX_SOURCE })}
            />
          ),
          top.data && top.data.length > 0 && (
            <CollectionCard
              key="top"
              to="/mas-escuchado"
              title="Tus más escuchadas"
              subtitle="Lo que más has escuchado este mes"
              cover={<TopCover className="w-full" />}
              onPlay={() => playList(top.data, 0, { source: { label: 'la lista', name: 'Lo más escuchado', to: '/mas-escuchado' } })}
            />
          ),
        ].filter(Boolean)}
      </Shelf>
      {(recs.data?.becauseYouListen ?? []).map((b) => (
        <Shelf key={b.artist.id} title={`Porque escuchas ${b.artist.name}`} label={`Porque escuchas ${b.artist.name}`}>
          {b.artists.map((a) => (
            <ArtistCard key={a.id} artist={a} />
          ))}
        </Shelf>
      ))}
      <Shelf title="Descubre fuera de tu biblioteca" label="Descubre fuera de tu biblioteca">
        {(discover.data ?? []).map((a) => (
          <ExternalArtistCard key={a.deezerId} artist={a} />
        ))}
      </Shelf>
      <Shelf title="Redescubre" label="Redescubre">
        {(recs.data?.rediscover ?? []).map((a) => (
          <AlbumCard key={a.id} album={a} />
        ))}
      </Shelf>
      <Shelf title="Añadidos hace poco" to="/albumes?orden=recientes" label="Añadidos hace poco">
        {(added.data ?? []).map((a) => (
          <AlbumCard key={a.id} album={a} />
        ))}
      </Shelf>
      <Shelf title="Tus artistas" to="/artistas" label="Tus artistas">
        {rotate(artists.data ?? [], 12).map((a) => (
          <ArtistCard key={a.id} artist={a} />
        ))}
      </Shelf>
      <Shelf title="Álbumes" to="/albumes" label="Álbumes">
        {rotate(albums.data ?? [], 12).map((a) => (
          <AlbumCard key={a.id} album={a} />
        ))}
      </Shelf>
    </section>
  );
}
