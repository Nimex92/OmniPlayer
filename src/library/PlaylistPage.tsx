import { useRef, useState } from 'react';
import { Link, useNavigate, useParams } from 'react-router-dom';
import { Bookmark, BookmarkCheck, MoreHorizontal, Pencil, Trash2 } from 'lucide-react';
import { useSession } from '../auth/useSession.ts';
import { usePlayer } from '../player/store.ts';
import { useCoverColor } from '../ui/coverColor.ts';
import { ConfirmDialog, PromptDialog } from '../ui/Dialog.tsx';
import { formatLength, plural } from '../ui/format.ts';
import { Menu } from '../ui/Menu.tsx';
import { Loading, Problem } from '../ui/States.tsx';
import { toast } from '../ui/Toast.tsx';
import { PlayActions, StickyHead, Wash } from './Hero.tsx';
import { usePlaylist, usePlaylistActions } from './mine.ts';
import { PlaylistCover } from './PlaylistCover.tsx';
import { TrackList } from './TrackList.tsx';

/**
 * Una lista: cabecera como la de un álbum y sus canciones en orden. Si es tuya, el interruptor «Pública» y el «⋯» para
 * renombrar o borrar; si es de otra persona (pública), solo escucharla y guardarla en tu biblioteca.
 */
export function PlaylistPage() {
  const { id = '' } = useParams();
  const { user } = useSession();
  const q = usePlaylist(id);
  const actions = usePlaylistActions();
  const playList = usePlayer((s) => s.playList);
  const navigate = useNavigate();
  const color = useCoverColor(q.data?.coverTrackIds[0] ?? null);
  const playRow = useRef<HTMLDivElement>(null);
  const [dialog, setDialog] = useState<'rename' | 'delete' | 'public' | null>(null);
  if (q.isPending) return <Loading />;
  if (q.isError) return <Problem error={q.error} />;
  const p = q.data;
  const mine = p.owner.id === user?.id;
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
              {mine ? <Link to="/perfil" className="font-bold text-fog hover:underline">{p.owner.name}</Link> : <>de <Link to={`/perfil/${p.owner.id}`} className="font-bold text-fog hover:underline">{p.owner.name}</Link></>}, {plural(p.trackCount, 'canción', 'canciones')}
              {p.trackCount > 0 && `, ${formatLength(p.durationMs)}`}.
            </p>
          </div>
        </header>
        <PlayActions ref={playRow} label="Reproducir" disabled={!tracks.length} onPlay={play} onShuffle={() => playList(tracks, 0, { shuffle: true, source })}>
          {mine ? (
            <>
              <label className="relative flex cursor-pointer items-center gap-3 text-sm font-semibold">
                <input
                  type="checkbox"
                  role="switch"
                  aria-checked={p.isPublic}
                  checked={p.isPublic}
                  onChange={(e) => (e.target.checked ? setDialog('public') : void actions.setPublic(p.id, false).catch((err: Error) => toast(err.message)))}
                  className="peer absolute inset-0 z-10 size-full cursor-pointer opacity-0"
                />
                <span
                  aria-hidden
                  className="relative h-6 w-11 shrink-0 rounded-full bg-fog/20 transition-colors peer-checked:bg-orchid peer-focus-visible:outline-2 peer-focus-visible:outline-offset-2 peer-focus-visible:outline-orchid after:absolute after:top-0.5 after:left-0.5 after:size-5 after:rounded-full after:bg-fog after:transition-transform peer-checked:after:translate-x-5"
                />
                Pública
              </label>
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
            </>
          ) : (
            <button
              type="button"
              aria-pressed={p.saved}
              onClick={() => (p.saved ? actions.unsave(p) : actions.save(p)).catch((err: Error) => toast(err.message))}
              className="flex items-center gap-2 rounded-full border border-fog/30 px-4 py-2 text-sm font-semibold transition hover:border-fog hover:bg-fog/5"
            >
              {p.saved ? <BookmarkCheck className="size-5" aria-hidden /> : <Bookmark className="size-5" aria-hidden />}
              {p.saved ? 'Quitar de tu biblioteca' : 'Guardar en tu biblioteca'}
            </button>
          )}
        </PlayActions>
      </Wash>
      {!tracks.length && (
        <div className="py-4">
          {mine ? (
            <>
              <p className="font-bold">Esta lista está vacía</p>
              <p className="mt-1 text-haze">Añade canciones desde el menú ⋯ de cualquier canción o álbum.</p>
            </>
          ) : (
            <p className="text-haze">Esta lista está vacía.</p>
          )}
        </div>
      )}
      {tracks.length > 0 && <TrackList tracks={tracks} showAlbum playlist={mine ? p : undefined} source={source} />}
      {dialog === 'rename' && (
        <PromptDialog title="Cambiar nombre" label="Nombre" initial={p.name} confirm="Guardar" onSubmit={(name) => actions.rename(p.id, name)} onClose={() => setDialog(null)} />
      )}
      {dialog === 'public' && (
        <ConfirmDialog
          title="¿Hacer pública esta lista?"
          message="La verán todas las personas de este servidor."
          confirm="Hacer pública"
          onConfirm={() => actions.setPublic(p.id, true)}
          onClose={() => setDialog(null)}
        />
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
