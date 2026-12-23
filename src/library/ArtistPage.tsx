import { useParams } from 'react-router-dom';
import { tracksOfAlbums, useArtist } from './queries.ts';
import { AlbumGrid } from './AlbumGrid.tsx';
import { Cover } from './Cover.tsx';
import { PlayActions, Wash } from './Hero.tsx';
import { usePlayer } from '../player/store.ts';
import { useCoverColor } from '../ui/coverColor.ts';
import { plural } from '../ui/format.ts';
import { Loading, Problem } from '../ui/States.tsx';

export function ArtistPage() {
  const { id = '' } = useParams();
  const q = useArtist(id);
  const playList = usePlayer((s) => s.playList);
  const color = useCoverColor(q.data?.artist.coverTrackId ?? null);
  if (q.isPending) return <Loading />;
  if (q.isError) return <Problem error={q.error} />;
  const { artist, albums } = q.data;
  const playAll = async (shuffle: boolean) => playList(await tracksOfAlbums(albums), 0, { shuffle });
  return (
    <section>
      <Wash color={color}>
        <header className="flex flex-col items-center gap-5 md:flex-row md:items-end md:gap-7">
          <Cover trackId={artist.coverTrackId} alt="" size={600} className="size-40 rounded-full shadow-[0_8px_40px_rgb(0_0_0/0.55)] md:size-52" />
          <div className="min-w-0 self-stretch md:self-auto">
            <h1 className="font-display text-[clamp(2.25rem,7vw,6rem)] leading-none font-extrabold tracking-tight [overflow-wrap:anywhere]">{artist.name}</h1>
            <p className="mt-3 text-sm text-fog/80">
              {plural(artist.albumCount, 'álbum', 'álbumes')}, {plural(artist.trackCount, 'canción', 'canciones')}.
            </p>
          </div>
        </header>
        <PlayActions label="Reproducir todo" onPlay={() => playAll(false)} onShuffle={() => playAll(true)} />
      </Wash>
      <h2 className="mb-4 text-2xl font-bold">Álbumes</h2>
      <AlbumGrid albums={albums} showArtist={false} />
    </section>
  );
}
