import { useRef } from 'react';
import { ListPlus, MoreHorizontal } from 'lucide-react';
import { useNavigate } from 'react-router-dom';
import { usePlayer, type PlaySource } from '../player/store.ts';
import { useCoverColor } from '../ui/coverColor.ts';
import { formatLength, plural } from '../ui/format.ts';
import { Menu } from '../ui/Menu.tsx';
import { Loading, Problem } from '../ui/States.tsx';
import { toast } from '../ui/Toast.tsx';
import { PlayActions, StickyHead, Wash } from './Hero.tsx';
import { usePlaylistActions } from './mine.ts';
import { MixCover } from './PlaylistCover.tsx';
import { useMix } from './recs.ts';
import { TrackList } from './TrackList.tsx';

export const MIX_SOURCE: PlaySource = { label: 'la lista', name: 'Tu mix del día', to: '/mix' };
const dayName = (iso: string) => new Date(`${iso}T12:00:00`).toLocaleDateString('es-ES', { day: 'numeric', month: 'long' });

/** Tu mix del día: como una lista, pero hecha por OmniPlayer cada día. Se puede guardar como lista propia. */
export function MixPage() {
  const q = useMix();
  const playList = usePlayer((s) => s.playList);
  const actions = usePlaylistActions();
  const navigate = useNavigate();
  const covers = (q.data?.tracks ?? []).filter((t) => t.hasCover).map((t) => t.id);
  const color = useCoverColor(covers[0] ?? null);
  const playRow = useRef<HTMLDivElement>(null);
  if (q.isPending) return <Loading />;
  if (q.isError) return <Problem error={q.error} />;
  const { tracks, generatedFor } = q.data;
  const play = () => playList(tracks, 0, { source: MIX_SOURCE });
  const save = async () => {
    try {
      const p = await actions.create(`Mix del ${dayName(generatedFor)}`);
      await actions.addTracks(p, tracks);
      navigate(`/listas/${p.id}`);
    } catch (e) {
      toast((e as Error).message);
    }
  };
  return (
    <article>
      <StickyHead color={color} title="Tu mix del día" label="Reproducir Tu mix del día" onPlay={play} watch={playRow} />
      <Wash color={color}>
        <header className="flex flex-col gap-5 md:flex-row md:items-end md:gap-6">
          <MixCover tracks={tracks} size={600} className="mx-auto w-full max-w-64 rounded-md shadow-[0_8px_40px_rgb(0_0_0/0.55)] md:mx-0 md:size-48 lg:size-56" />
          <div className="min-w-0 pb-1">
            <h1 className="font-display text-[clamp(2rem,5.5vw,5rem)] leading-[1.02] font-extrabold tracking-tight">Tu mix del día</h1>
            <p className="mt-3 max-w-xl text-sm text-fog/80">Lo que más escuchas y cosas parecidas de tu biblioteca. Cambia cada día.</p>
            <p className="mt-1 text-sm text-fog/80">
              {plural(tracks.length, 'canción', 'canciones')}
              {tracks.length > 0 && `, ${formatLength(tracks.reduce((n, t) => n + (t.durationMs ?? 0), 0))}`}.
            </p>
          </div>
        </header>
        <PlayActions ref={playRow} label="Reproducir" disabled={!tracks.length} onPlay={play} onShuffle={() => playList(tracks, 0, { shuffle: true, source: MIX_SOURCE })}>
          <Menu
            label="Más opciones de Tu mix del día"
            className="grid size-11 place-items-center rounded-full text-haze transition hover:scale-105 hover:text-fog"
            items={() => [{ label: 'Guardar como lista', icon: ListPlus, onSelect: save }]}
          >
            <MoreHorizontal className="size-7" aria-hidden />
          </Menu>
        </PlayActions>
      </Wash>
      {tracks.length > 0 ? <TrackList tracks={tracks} showAlbum source={MIX_SOURCE} /> : <p className="text-haze">Todavía no hay música para hacer un mix.</p>}
    </article>
  );
}
