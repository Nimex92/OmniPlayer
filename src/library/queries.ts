import { useInfiniteQuery, useQuery } from '@tanstack/react-query';
import { api } from '../api/client.ts';
import type { Album, Artist, Page, SearchResult, Track } from '../api/types.ts';

const PAGE = 50;

export const useAlbums = () =>
  useInfiniteQuery({
    queryKey: ['albums'],
    queryFn: ({ pageParam }) => api<Page<Album>>(`/albums?limit=${PAGE}&offset=${pageParam}`),
    initialPageParam: 0,
    getNextPageParam: (last, pages) => {
      const loaded = pages.reduce((n, p) => n + p.items.length, 0);
      return loaded < last.total ? loaded : undefined;
    },
  });

export const useAlbum = (id: string) => useQuery({ queryKey: ['album', id], queryFn: () => api<{ album: Album; tracks: Track[] }>(`/albums/${id}`) });

export const useArtists = () => useQuery({ queryKey: ['artists'], queryFn: async () => (await api<{ items: Artist[] }>('/artists')).items });

export const useArtist = (id: string) => useQuery({ queryKey: ['artist', id], queryFn: () => api<{ artist: Artist; albums: Album[] }>(`/artists/${id}`) });

export const useSearch = (q: string) =>
  useQuery({ queryKey: ['search', q], queryFn: () => api<SearchResult>(`/search?q=${encodeURIComponent(q)}`), enabled: q.trim().length > 0, placeholderData: (prev) => prev });

/** Todas las pistas de varios álbumes, en el orden de los álbumes. */
export async function tracksOfAlbums(albums: Album[]): Promise<Track[]> {
  const all = await Promise.all(albums.map((a) => api<{ tracks: Track[] }>(`/albums/${a.id}`)));
  return all.flatMap((r) => r.tracks);
}
