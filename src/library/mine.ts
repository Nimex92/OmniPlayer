import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { api } from '../api/client.ts';
import type { Playlist, PlaylistDetail, Track } from '../api/types.ts';
import { toast } from '../ui/Toast.tsx';

/** Lo de cada usuario (fase 2): me gusta y listas propias. Todo vive en el servidor. */

const LIKES = ['me', 'likes'] as const;
const LIKED_TRACKS = ['me', 'likes', 'tracks'] as const;
const PLAYLISTS = ['me', 'playlists'] as const;
const SAVED = ['me', 'saved-playlists'] as const;
const playlistKey = (id: string) => ['me', 'playlists', id] as const;

export const useLikedIds = () =>
  useQuery({ queryKey: LIKES, queryFn: async () => new Set((await api<{ trackIds: string[] }>('/me/likes')).trackIds) });

export const useLikedTracks = () => useQuery({ queryKey: LIKED_TRACKS, queryFn: async () => (await api<{ tracks: Track[] }>('/me/likes/tracks')).tracks });

/** Marca o quita «me gusta» al momento (sin esperar al servidor) y lo deshace si falla. */
export function useToggleLike() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: ({ track, liked }: { track: Track; liked: boolean }) => api(`/me/likes/${track.id}`, { method: liked ? 'PUT' : 'DELETE' }),
    onMutate: async ({ track, liked }) => {
      await qc.cancelQueries({ queryKey: LIKES, exact: true });
      const before = qc.getQueryData<Set<string>>(LIKES);
      const next = new Set(before);
      if (liked) next.add(track.id);
      else next.delete(track.id);
      qc.setQueryData(LIKES, next);
      return { before };
    },
    onError: (e, _v, ctx) => {
      qc.setQueryData(LIKES, ctx?.before);
      toast(e.message);
    },
    onSuccess: (_d, { liked }) => toast(liked ? 'Añadida a Tus me gusta' : 'Quitada de Tus me gusta'),
    onSettled: () => qc.invalidateQueries({ queryKey: LIKED_TRACKS }),
  });
}

export const usePlaylists = () => useQuery({ queryKey: PLAYLISTS, queryFn: async () => (await api<{ items: Playlist[] }>('/me/playlists')).items });

export const usePlaylist = (id: string) =>
  useQuery({ queryKey: playlistKey(id), queryFn: async () => (await api<{ playlist: PlaylistDetail }>(`/playlists/${id}`)).playlist });

export const useSavedPlaylists = () => useQuery({ queryKey: SAVED, queryFn: async () => (await api<{ items: Playlist[] }>('/me/saved-playlists')).items });

/** «Mi lista n.º N», con el primer número libre. */
export function nextPlaylistName(existing: Playlist[] = []): string {
  const used = new Set(existing.map((p) => p.name));
  let n = existing.length + 1;
  while (used.has(`Mi lista n.º ${n}`)) n++;
  return `Mi lista n.º ${n}`;
}

/** Operaciones sobre las listas; cada una deja al día la lista afectada y el resumen de «Tu biblioteca». */
export function usePlaylistActions() {
  const qc = useQueryClient();
  const refresh = (p?: PlaylistDetail) => {
    if (p) qc.setQueryData(playlistKey(p.id), p);
    return Promise.all([qc.invalidateQueries({ queryKey: PLAYLISTS, exact: true }), qc.invalidateQueries({ queryKey: SAVED }), qc.invalidateQueries({ queryKey: ['me', 'profile'] })]);
  };
  const create = async (name?: string) => {
    const lists = qc.getQueryData<Playlist[]>(PLAYLISTS) ?? (await api<{ items: Playlist[] }>('/me/playlists')).items;
    const { playlist } = await api<{ playlist: Playlist }>('/me/playlists', { method: 'POST', json: { name: name ?? nextPlaylistName(lists) } });
    await refresh();
    return playlist;
  };
  const addTracks = async (playlist: Pick<Playlist, 'id' | 'name'>, tracks: Track[]) => {
    const r = await api<{ playlist: PlaylistDetail }>(`/me/playlists/${playlist.id}/tracks`, { method: 'POST', json: { trackIds: tracks.map((t) => t.id) } });
    await refresh(r.playlist);
    toast(tracks.length === 1 ? `Añadida a «${r.playlist.name}»` : `Añadidas ${tracks.length} canciones a «${r.playlist.name}»`);
  };
  const removeEntry = async (playlistId: string, entryId: number) => {
    const r = await api<{ playlist: PlaylistDetail }>(`/me/playlists/${playlistId}/entries/${entryId}`, { method: 'DELETE' });
    await refresh(r.playlist);
    toast('Quitada de la lista');
  };
  const move = async (p: PlaylistDetail, from: number, to: number) => {
    const ids = p.entries.map((e) => e.id);
    const [moved] = ids.splice(from, 1);
    ids.splice(to, 0, moved!);
    // Al momento en pantalla; si el servidor no lo acepta, se vuelve a pedir la lista.
    qc.setQueryData(playlistKey(p.id), { ...p, entries: ids.map((id) => p.entries.find((e) => e.id === id)!) });
    try {
      const r = await api<{ playlist: PlaylistDetail }>(`/me/playlists/${p.id}/order`, { method: 'PUT', json: { entryIds: ids } });
      await refresh(r.playlist);
    } catch (e) {
      toast((e as Error).message);
      await qc.invalidateQueries({ queryKey: playlistKey(p.id) });
    }
  };
  const rename = async (id: string, name: string) => {
    await api(`/me/playlists/${id}`, { method: 'PATCH', json: { name } });
    await qc.invalidateQueries({ queryKey: playlistKey(id) });
    await refresh();
  };
  const remove = async (id: string) => {
    await api(`/me/playlists/${id}`, { method: 'DELETE' });
    qc.removeQueries({ queryKey: playlistKey(id) });
    await refresh();
    toast('Lista borrada');
  };
  const setPublic = async (id: string, isPublic: boolean) => {
    await api(`/me/playlists/${id}`, { method: 'PATCH', json: { isPublic } });
    await qc.invalidateQueries({ queryKey: playlistKey(id) });
    await refresh();
    toast(isPublic ? 'Ahora la lista es pública' : 'Ahora la lista es privada');
  };
  const save = async (p: Playlist) => {
    await api(`/me/saved-playlists/${p.id}`, { method: 'PUT' });
    await qc.invalidateQueries({ queryKey: playlistKey(p.id) });
    await refresh();
    toast('Guardada en tu biblioteca');
  };
  const unsave = async (p: Playlist) => {
    await api(`/me/saved-playlists/${p.id}`, { method: 'DELETE' });
    await qc.invalidateQueries({ queryKey: playlistKey(p.id) });
    await refresh();
    toast('Quitada de tu biblioteca');
  };
  return { create, addTracks, removeEntry, move, rename, remove, setPublic, save, unsave };
}
