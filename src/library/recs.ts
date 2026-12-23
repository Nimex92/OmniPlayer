import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { api } from '../api/client.ts';
import type { Album, Artist, DiscoverArtist, ExternalArtist, ExternalTrack, Track, WishlistItem } from '../api/types.ts';
import { usePlayer } from '../player/store.ts';
import { toast } from '../ui/Toast.tsx';

/** Fase 3: lo que OmniPlayer te propone. Todo se calcula en el servidor. */

export type TopRange = '30d' | 'all';

export const useMix = () => useQuery({ queryKey: ['me', 'mix'], queryFn: () => api<{ tracks: Track[]; generatedFor: string }>('/me/mix') });

export const useTopTracks = (range: TopRange) =>
  useQuery({ queryKey: ['me', 'top', 'tracks', range], staleTime: 0, queryFn: async () => (await api<{ tracks: Track[] }>(`/me/top/tracks?range=${range}`)).tracks });

export const useTopArtists = (range: TopRange) =>
  useQuery({
    queryKey: ['me', 'top', 'artists', range],
    staleTime: 0,
    queryFn: async () => (await api<{ artists: (Artist & { plays: number })[] }>(`/me/top/artists?range=${range}`)).artists,
  });

export const useRecommendations = () =>
  useQuery({ queryKey: ['me', 'recommendations'], queryFn: () => api<{ becauseYouListen: { artist: Artist; artists: Artist[] }[]; rediscover: Album[] }>('/me/recommendations') });

/** Lo de fuera falla sin hacer ruido: si Deezer no responde, el estante simplemente no sale. */
export const useDiscover = () =>
  useQuery({ queryKey: ['me', 'discover'], staleTime: 10 * 60_000, retry: false, queryFn: async () => (await api<{ artists: DiscoverArtist[] }>('/me/discover')).artists });

export const useExternalArtist = (id: number) =>
  useQuery({ queryKey: ['discover', 'artist', id], queryFn: () => api<{ artist: ExternalArtist; tracks: ExternalTrack[] }>(`/discover/artists/${id}`) });

export const useWishlist = () => useQuery({ queryKey: ['me', 'wishlist'], queryFn: async () => (await api<{ items: WishlistItem[] }>('/me/wishlist')).items });

export const externalPicture = (deezerId: number) => `/api/v1/discover/artists/${deezerId}/picture`;
export const externalCover = (deezerTrackId: number) => `/api/v1/discover/tracks/${deezerTrackId}/cover`;
export const previewUrl = (deezerTrackId: number) => `/api/v1/discover/tracks/${deezerTrackId}/preview`;

/** «La quiero» / quitarla de la lista de deseos. */
export function useWish() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: ({ id, want }: { id: number; title: string; want: boolean }) => api(`/me/wishlist/${id}`, { method: want ? 'PUT' : 'DELETE' }),
    onSuccess: (_d, { want }) => toast(want ? 'Apuntada en tu lista de deseos' : 'Quitada de tu lista de deseos'),
    onError: (e) => toast(e.message),
    onSettled: () => Promise.all([qc.invalidateQueries({ queryKey: ['me', 'wishlist'] }), qc.invalidateQueries({ queryKey: ['discover', 'artist'] })]),
  });
}

/** Radio de una canción: la pone a sonar ya, diciendo de dónde viene. */
export async function startRadio(track: Track) {
  try {
    const { tracks } = await api<{ tracks: Track[] }>(`/tracks/${track.id}/radio`);
    usePlayer.getState().playList(tracks, 0, { source: { label: 'la radio de', name: track.title, to: `/albumes/${track.albumId}` } });
  } catch (e) {
    toast((e as Error).message);
  }
}
