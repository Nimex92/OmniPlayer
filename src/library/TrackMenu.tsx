import { useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { useQueryClient } from '@tanstack/react-query';
import { ArrowDown, ArrowUp, Disc3, Heart, ListPlus, Mic2, MoreHorizontal, Plus, Radio, Trash2, X } from 'lucide-react';
import { useSession } from '../auth/useSession.ts';
import { ConfirmDialog } from '../ui/Dialog.tsx';
import { removeDownload, useAdminDownloads } from './downloads.ts';
import { startRadio } from './recs.ts';
import type { PlaylistDetail, Track } from '../api/types.ts';
import { Menu, type MenuItem } from '../ui/Menu.tsx';
import { useLikedIds, usePlaylistActions, usePlaylists, useToggleLike } from './mine.ts';

/** Opciones «Añadir a lista»: una nueva y las existentes (la última tocada primero). */
export function useAddToPlaylistItems(tracks: () => Track[]): MenuItem {
  const lists = usePlaylists().data ?? [];
  const actions = usePlaylistActions();
  return {
    label: 'Añadir a lista',
    icon: ListPlus,
    submenu: () => [
      {
        label: 'Nueva lista',
        icon: Plus,
        onSelect: async () => {
          const p = await actions.create();
          await actions.addTracks(p, tracks());
        },
      },
      ...lists.map((p) => ({ label: p.name, onSelect: () => actions.addTracks(p, tracks()) })),
    ],
  };
}

/** Dentro de una lista: la entrada y su sitio, para subir, bajar o quitar. */
export interface InPlaylist {
  playlist: PlaylistDetail;
  index: number;
}

/**
 * El «⋯» de una canción: me gusta, añadir a lista, radio, ir al álbum o al artista; en una lista, ordenar y quitar;
 * y, para un administrador, borrar de la biblioteca lo que descargó OmniPlayer (nunca tus archivos de siempre).
 */
export function TrackMenu({ track, inPlaylist, className = '' }: { track: Track; inPlaylist?: InPlaylist; className?: string }) {
  const navigate = useNavigate();
  const liked = useLikedIds().data?.has(track.id) ?? false;
  const toggle = useToggleLike();
  const actions = usePlaylistActions();
  const add = useAddToPlaylistItems(() => [track]);
  const qc = useQueryClient();
  const admin = useSession().user?.role === 'admin';
  const downloaded = useAdminDownloads(admin).data?.find((d) => d.trackId === track.id && d.status === 'done' && d.path);
  const [confirming, setConfirming] = useState(false);
  const items = (): MenuItem[] => {
    const list: MenuItem[] = [
      liked
        ? { label: 'Quitar de Tus me gusta', icon: Heart, onSelect: () => toggle.mutate({ track, liked: false }) }
        : { label: 'Añadir a Tus me gusta', icon: Heart, onSelect: () => toggle.mutate({ track, liked: true }) },
      add,
      { label: 'Iniciar radio', icon: Radio, onSelect: () => startRadio(track) },
    ];
    if (inPlaylist) {
      const { playlist, index } = inPlaylist;
      const entry = playlist.entries[index]!;
      list.push(
        { label: 'Subir', icon: ArrowUp, disabled: index === 0, onSelect: () => actions.move(playlist, index, index - 1) },
        { label: 'Bajar', icon: ArrowDown, disabled: index === playlist.entries.length - 1, onSelect: () => actions.move(playlist, index, index + 1) },
        { label: 'Quitar de esta lista', icon: Trash2, danger: true, onSelect: () => actions.removeEntry(playlist.id, entry.id) },
      );
    }
    list.push({ label: 'Ir al álbum', icon: Disc3, onSelect: () => navigate(`/albumes/${track.albumId}`) }, { label: 'Ir al artista', icon: Mic2, onSelect: () => navigate(`/artistas/${track.artistId}`) });
    if (downloaded) list.push({ label: 'Borrar de la biblioteca', icon: X, danger: true, onSelect: () => setConfirming(true) });
    return list;
  };
  return (
    <>
      <Menu label={`Más opciones de ${track.title}`} items={items} className={`grid size-8 place-items-center rounded-full text-haze transition hover:text-fog ${className}`}>
        <MoreHorizontal className="size-5" aria-hidden />
      </Menu>
      {confirming && downloaded && (
        <ConfirmDialog
          title="Borrar de la biblioteca"
          message={<>Se borrará el archivo de «{track.title}» que descargó OmniPlayer. Desaparece de la biblioteca de todos y de sus listas.</>}
          confirm="Borrar"
          onConfirm={() => removeDownload(downloaded, qc)}
          onClose={() => setConfirming(false)}
        />
      )}
    </>
  );
}
