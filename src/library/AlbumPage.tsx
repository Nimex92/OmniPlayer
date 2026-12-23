import { Link, useParams } from 'react-router-dom';
import { Play, Shuffle } from 'lucide-react';
import { useAlbum } from './queries.ts';
import { Cover } from './Cover.tsx';
import { TrackList } from './TrackList.tsx';
import { usePlayer } from '../player/store.ts';
import { formatLength, plural } from '../ui/format.ts';
import { Loading, Problem } from '../ui/States.tsx';

export function AlbumPage() {
  const { id = '' } = useParams();
  const q = useAlbum(id);
  const playList = usePlayer((s) => s.playList);
  if (q.isPending) return <Loading />;
  if (q.isError) return <Problem error={q.error} />;
  const { album, tracks } = q.data;
  return (
    <article>
      <header className="mb-8 flex flex-col gap-6 sm:flex-row sm:items-end">
        <Cover trackId={album.coverTrackId} alt={`Carátula de ${album.title}`} size={600} className="w-full max-w-64 rounded-xl shadow-2xl shadow-violet/20 sm:w-56" />
        <div className="min-w-0">
          <h1 className="text-3xl font-bold md:text-5xl">{album.title}</h1>
          <p className="mt-2 text-haze">
            <Link to={`/artistas/${album.artistId}`} className="font-semibold text-fog hover:underline">
              {album.artist}
            </Link>
            {album.year ? `, ${album.year}` : ''}. {plural(album.trackCount, 'canción', 'canciones')}, {formatLength(album.durationMs)}.
          </p>
          <div className="mt-5 flex gap-3">
            <button type="button" onClick={() => playList(tracks, 0)} className="bg-brand flex items-center gap-2 rounded-full px-6 py-3 font-semibold text-white">
              <Play className="size-5 fill-current" aria-hidden /> Reproducir
            </button>
            <button type="button" onClick={() => playList(tracks, 0, { shuffle: true })} className="flex items-center gap-2 rounded-full border border-line px-5 py-3 font-semibold">
              <Shuffle className="size-5" aria-hidden /> Aleatorio
            </button>
          </div>
        </div>
      </header>
      <TrackList tracks={tracks} />
    </article>
  );
}
