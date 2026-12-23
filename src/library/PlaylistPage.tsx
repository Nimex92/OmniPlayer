import { useRef, useState } from 'react';
import { useNavigate, useParams } from 'react-router-dom';
import { MoreHorizontal, Pencil, Trash2 } from 'lucide-react';
import { useSession } from '../auth/useSession.ts';
import { usePlayer } from '../player/store.ts';
import { useCoverColor } from '../ui/coverColor.ts';
import { ConfirmDialog, PromptDialog } from '../ui/Dialog.tsx';
import { formatLength, plural } from '../ui/format.ts';
import { Menu } from '../ui/Menu.tsx';
import { Loading, Problem } from '../ui/States.tsx';
import { PlayActions, StickyHead, Wash } from './Hero.tsx';
import { usePlaylist, usePlaylistActions } from './mine.ts';
import { PlaylistCover } from './PlaylistCover.tsx';
import { TrackList } from './TrackList.tsx';

/** Una lista propia: cabecera como la de un álbum, sus canciones en orden y el «⋯» para renombrar o borrar. */
export function PlaylistPage() {
  const { id = '' } = useParams();
  const { user } = useSession();
  const q = usePlaylist(id);
  const actions = usePlaylistActions();
  const playList = usePlayer((s) => s.playList);
  const navigate = useNavigate();
  const color = useCoverColor(q.data?.coverTrackIds[0] ?? null);
  const playRow = useRef<HTMLDivElement>(null);
  const [dialog, setDialog] = useState<'rename' | 'delete' | null>(null);
  if (q.isPending) return <Loading />;
  if (q.isError) return <Problem error={q.error} />;
  const p = q.data;
  const tracks = p.entries.map((e) => e.track);
  const source = { label: 'la lista', name: p.name, to: `/listas/${p.id}` };
  const play = () => playList(tracks, 0, { source });
  return (
    <article>
      <StickyHead color={color} title={p.name} label={`Reproducir ${p.name}`} onPlay={play} watch={playRow} />
      <Wash color={color}>
        <header className="flex flex-col gap-5 md:flex-row md:items-end md:gap-6">
          <PlaylistCover trackIds={p.coverTrackIds} size={600} className="mx-auto w-full max-w-64 rounded-md shadow-[0_8px_40px_rgb(0_0_0/0.55)] md:mx-0 md:size-48 lg:size-56" />
          <div className="min-w-0 pb-1">
            <h1 className="line-clamp-3 font-display text-[clamp(1.75rem,4.5vw,4.5rem)] leading-[1.02] font-extrabold tracking-tight [overflow-wrap:anywhere]">{p.name}</h1>
            <p className="mt-3 text-sm text-fog/80">
              <span className="font-bold text-fog">{user?.name}</span>, {plural(p.trackCount, 'canción', 'canciones')}
              {p.trackCount > 0 && `, ${formatLength(p.durationMs)}`}.
            </p>
          </div>
        </header>
        <PlayActions ref={playRow} label="Reproducir" disabled={!tracks.length} onPlay={play} onShuffle={() => playList(tracks, 0, { shuffle: true, source })}>
          <Menu
            label={`Más opciones de la lista ${p.name}`}
            className="grid size-11 place-items-center rounded-full text-haze transition hover:scale-105 hover:text-fog"
            items={() => [
              { label: 'Cambiar nombre', icon: Pencil, onSelect: () => setDialog('rename') },
              { label: 'Borrar lista', icon: Trash2, danger: true, onSelect: () => setDialog('delete') },
            ]}
          >
            <MoreHorizontal className="size-7" aria-hidden />
          </Menu>
        </PlayActions>
      </Wash>
      {!tracks.length && (
        <div className="py-4">
          <p className="font-bold">Esta lista está vacía</p>
          <p className="mt-1 text-haze">Añade canciones desde el menú ⋯ de cualquier canción o álbum.</p>
        </div>
      )}
      {tracks.length > 0 && <TrackList tracks={tracks} showAlbum playlist={p} source={source} />}
      {dialog === 'rename' && (
        <PromptDialog title="Cambiar nombre" label="Nombre" initial={p.name} confirm="Guardar" onSubmit={(name) => actions.rename(p.id, name)} onClose={() => setDialog(null)} />
      )}
      {dialog === 'delete' && (
        <ConfirmDialog
          title="Borrar lista"
          message={<>Se borrará «{p.name}». Las canciones siguen en tu biblioteca.</>}
          confirm="Borrar"
          onConfirm={async () => {
            await actions.remove(p.id);
            navigate('/', { replace: true });
          }}
          onClose={() => setDialog(null)}
        />
      )}
    </article>
  );
}
