import { useInfiniteQuery, useQuery } from '@tanstack/react-query';
import { api } from '../api/client.ts';
import type { Album, Artist, Page, SearchResult, Track } from '../api/types.ts';

const PAGE = 50;

export const useAlbums = (sort: 'title' | 'recent' = 'title') =>
  useInfiniteQuery({
    queryKey: ['albums', 'pages', sort],
    queryFn: ({ pageParam }) => api<Page<Album>>(`/albums?limit=${PAGE}&offset=${pageParam}&sort=${sort}`),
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

/** Los últimos álbumes añadidos a la biblioteca. */
export const useRecentlyAdded = (limit = 12) =>
  useQuery({ queryKey: ['albums', 'recent', limit], queryFn: async () => (await api<Page<Album>>(`/albums?sort=recent&limit=${limit}`)).items });

/** Una tanda de álbumes en orden alfabético (estanterías y biblioteca lateral). */
export const useAlbumList = (limit = 500) =>
  useQuery({ queryKey: ['albums', 'list', limit], queryFn: async () => (await api<Page<Album>>(`/albums?limit=${limit}`)).items });

/** Lo último que ha escuchado quien tiene la sesión, por álbum. Se renueva cada vez que se vuelve al inicio. */
export const useMyRecent = () =>
  useQuery({ queryKey: ['me', 'recent'], queryFn: async () => (await api<{ albums: Album[] }>('/me/recent')).albums, staleTime: 0 });

/** Las populares de un artista. */
export const useArtistTop = (id: string) => useQuery({ queryKey: ['artist', id, 'top'], queryFn: async () => (await api<{ tracks: Track[] }>(`/artists/${id}/top`)).tracks });
