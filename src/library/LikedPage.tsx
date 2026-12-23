import { useRef } from 'react';
import { useSession } from '../auth/useSession.ts';
import { usePlayer } from '../player/store.ts';
import { formatLength, plural } from '../ui/format.ts';
import { Loading, Problem } from '../ui/States.tsx';
import { PlayActions, StickyHead, Wash } from './Hero.tsx';
import { useLikedTracks } from './mine.ts';
import { LikedCover } from './PlaylistCover.tsx';
import { TrackList } from './TrackList.tsx';

const LIKED_COLOR = 'hsl(266 60% 38%)';
const SOURCE = { label: 'la lista', name: 'Tus me gusta', to: '/me-gusta' };

/** «Tus me gusta»: las canciones con corazón, la última primero. */
export function LikedPage() {
  const { user } = useSession();
  const q = useLikedTracks();
  const playList = usePlayer((s) => s.playList);
  const actions = useRef<HTMLDivElement>(null);
  const tracks = q.data ?? [];
  const play = () => playList(tracks, 0, { source: SOURCE });
  return (
    <article>
      <StickyHead color={LIKED_COLOR} title="Tus me gusta" label="Reproducir Tus me gusta" onPlay={play} watch={actions} />
      <Wash color={LIKED_COLOR}>
        <header className="flex flex-col gap-5 md:flex-row md:items-end md:gap-6">
          <LikedCover className="mx-auto w-full max-w-64 rounded-md shadow-[0_8px_40px_rgb(0_0_0/0.55)] md:mx-0 md:size-48 lg:size-56" />
          <div className="min-w-0 pb-1">
            <h1 className="font-display text-[clamp(2rem,5.5vw,5rem)] leading-[1.02] font-extrabold tracking-tight">Tus me gusta</h1>
            <p className="mt-3 text-sm text-fog/80">
              <span className="font-bold text-fog">{user?.name}</span>
              {q.data && `, ${plural(tracks.length, 'canción', 'canciones')}${tracks.length ? `, ${formatLength(tracks.reduce((n, t) => n + (t.durationMs ?? 0), 0))}` : ''}.`}
            </p>
          </div>
        </header>
        <PlayActions ref={actions} label="Reproducir" disabled={!tracks.length} onPlay={play} onShuffle={() => playList(tracks, 0, { shuffle: true, source: SOURCE })} />
      </Wash>
      {q.isPending && <Loading />}
      {q.isError && <Problem error={q.error} />}
      {q.data && !tracks.length && <p className="text-haze">Las canciones a las que les des al corazón aparecerán aquí.</p>}
      {tracks.length > 0 && <TrackList tracks={tracks} showAlbum source={SOURCE} />}
    </article>
  );
}
