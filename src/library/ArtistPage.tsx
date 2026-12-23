import { useRef } from 'react';
import { useParams } from 'react-router-dom';
import { tracksOfAlbums, useArtist, useArtistTop } from './queries.ts';
import { AlbumGrid } from './AlbumGrid.tsx';
import { TrackList } from './TrackList.tsx';
import { PlayActions, StickyHead } from './Hero.tsx';
import { usePlayer } from '../player/store.ts';
import { useCoverColor } from '../ui/coverColor.ts';
import { plural } from '../ui/format.ts';
import { Loading, Problem } from '../ui/States.tsx';

export function ArtistPage() {
  const { id = '' } = useParams();
  const q = useArtist(id);
  const top = useArtistTop(id);
  const playList = usePlayer((s) => s.playList);
  const color = useCoverColor(q.data?.artist.coverTrackId ?? null);
  const actions = useRef<HTMLDivElement>(null);
  if (q.isPending) return <Loading />;
  if (q.isError) return <Problem error={q.error} />;
  const { artist, albums } = q.data;
  const playAll = async (shuffle: boolean) => playList(await tracksOfAlbums(albums), 0, { shuffle });
  return (
    <section>
      <StickyHead color={color} title={artist.name} label={`Reproducir ${artist.name}`} onPlay={() => playAll(false)} watch={actions} />
      {/* Cabecera tipo cartel: la portada más reciente a todo lo ancho, oscurecida hacia abajo, y el nombre encima. */}
      <header className="relative -mx-5 -mt-6 flex h-[min(22rem,45vh)] items-end overflow-hidden px-5 pb-6 md:-mx-6 md:px-6" style={{ background: color }}>
        {artist.coverTrackId && (
          <img src={`/api/v1/tracks/${artist.coverTrackId}/cover?size=600`} alt="" className="absolute inset-0 size-full object-cover object-[50%_30%] opacity-70" />
        )}
        <div className="absolute inset-0 bg-linear-to-t from-black/75 via-black/20 to-transparent" />
        <div className="relative min-w-0">
          <h1 className="font-display text-[clamp(2.5rem,8vw,6.5rem)] leading-[0.95] font-extrabold tracking-tight [overflow-wrap:anywhere] drop-shadow-[0_2px_16px_rgb(0_0_0/0.5)]">
            {artist.name}
          </h1>
          <p className="mt-3 text-sm font-medium text-fog/90">
            {plural(artist.albumCount, 'álbum', 'álbumes')}, {plural(artist.trackCount, 'canción', 'canciones')}.
          </p>
        </div>
      </header>
      <div className="wash -mx-5 px-5 md:-mx-6 md:px-6" style={{ '--wash': `color-mix(in oklab, ${color} 45%, var(--surface))` } as React.CSSProperties}>
        <PlayActions ref={actions} label="Reproducir todo" onPlay={() => playAll(false)} onShuffle={() => playAll(true)} />
      </div>
      {!!top.data?.length && (
        <div className="mb-10">
          <h2 className="mb-3 text-2xl font-bold">Populares</h2>
          <TrackList tracks={top.data} showCover compact />
        </div>
      )}
      <h2 className="mb-3 text-2xl font-bold">Discografía</h2>
      <AlbumGrid albums={albums.toReversed()} showArtist={false} />
    </section>
  );
}
