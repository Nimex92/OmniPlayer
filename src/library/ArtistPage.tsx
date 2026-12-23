import { useParams } from 'react-router-dom';
import { Play, Shuffle } from 'lucide-react';
import { tracksOfAlbums, useArtist } from './queries.ts';
import { AlbumGrid } from './AlbumGrid.tsx';
import { usePlayer } from '../player/store.ts';
import { plural } from '../ui/format.ts';
import { Loading, Problem } from '../ui/States.tsx';

export function ArtistPage() {
  const { id = '' } = useParams();
  const q = useArtist(id);
  const playList = usePlayer((s) => s.playList);
  if (q.isPending) return <Loading />;
  if (q.isError) return <Problem error={q.error} />;
  const { artist, albums } = q.data;
  const playAll = async (shuffle: boolean) => playList(await tracksOfAlbums(albums), 0, { shuffle });
  return (
    <section>
      <h1 className="text-4xl font-bold md:text-6xl">{artist.name}</h1>
      <p className="mt-2 text-haze">
        {plural(artist.albumCount, 'álbum', 'álbumes')}, {plural(artist.trackCount, 'canción', 'canciones')}.
      </p>
      <div className="mt-5 mb-10 flex gap-3">
        <button type="button" onClick={() => playAll(false)} className="bg-brand flex items-center gap-2 rounded-full px-6 py-3 font-semibold text-white">
          <Play className="size-5 fill-current" aria-hidden /> Reproducir todo
        </button>
        <button type="button" onClick={() => playAll(true)} className="flex items-center gap-2 rounded-full border border-line px-5 py-3 font-semibold">
          <Shuffle className="size-5" aria-hidden /> Aleatorio
        </button>
      </div>
      <AlbumGrid albums={albums} showArtist={false} />
    </section>
  );
}
