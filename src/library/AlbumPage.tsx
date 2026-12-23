import { Link, useParams } from 'react-router-dom';
import { useAlbum } from './queries.ts';
import { Cover } from './Cover.tsx';
import { TrackList } from './TrackList.tsx';
import { PlayActions, Wash } from './Hero.tsx';
import { usePlayer } from '../player/store.ts';
import { useCoverColor } from '../ui/coverColor.ts';
import { formatLength, plural } from '../ui/format.ts';
import { Loading, Problem } from '../ui/States.tsx';

export function AlbumPage() {
  const { id = '' } = useParams();
  const q = useAlbum(id);
  const playList = usePlayer((s) => s.playList);
  const color = useCoverColor(q.data?.album.coverTrackId ?? null);
  if (q.isPending) return <Loading />;
  if (q.isError) return <Problem error={q.error} />;
  const { album, tracks } = q.data;
  return (
    <article>
      <Wash color={color}>
        <header className="flex flex-col gap-5 md:flex-row md:items-end md:gap-7">
          <Cover
            trackId={album.coverTrackId}
            alt={`Carátula de ${album.title}`}
            size={600}
            className="mx-auto w-full max-w-64 rounded-md shadow-[0_8px_40px_rgb(0_0_0/0.55)] md:mx-0 md:size-48 lg:size-56"
          />
          <div className="min-w-0">
            <h1 className="font-display text-[clamp(1.75rem,5.5vw,5rem)] leading-[1.02] font-extrabold tracking-tight [overflow-wrap:anywhere]">{album.title}</h1>
            <p className="mt-3 text-sm text-fog/80">
              <Link to={`/artistas/${album.artistId}`} className="font-bold text-fog hover:underline">
                {album.artist}
              </Link>
              {album.year ? `, ${album.year}` : ''}. {plural(album.trackCount, 'canción', 'canciones')}, {formatLength(album.durationMs)}.
            </p>
          </div>
        </header>
        <PlayActions label="Reproducir" onPlay={() => playList(tracks, 0)} onShuffle={() => playList(tracks, 0, { shuffle: true })} />
      </Wash>
      <TrackList tracks={tracks} />
    </article>
  );
}
