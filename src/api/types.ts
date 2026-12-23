/** Tipos de la API v1, compartidos por el servidor y la web (y espejo de api/openapi.yaml). */

export interface User {
  id: string;
  email: string;
  name: string;
  role: 'admin' | 'user';
}

export interface Artist {
  id: string;
  name: string;
  albumCount: number;
  trackCount: number;
  coverTrackId: string | null;
}

export interface Album {
  id: string;
  title: string;
  artist: string;
  artistId: string;
  year: number | null;
  trackCount: number;
  durationMs: number;
  coverTrackId: string | null;
}

export interface Track {
  id: string;
  title: string;
  artist: string;
  album: string;
  albumId: string;
  artistId: string;
  trackNo: number | null;
  discNo: number | null;
  durationMs: number | null;
  codec: string | null;
  bitrate: number | null;
  hasCover: boolean;
}

export interface Page<T> {
  items: T[];
  total: number;
}

export interface SearchResult {
  artists: Artist[];
  albums: Album[];
  tracks: Track[];
}

export const NO_ALBUM = 'Sin álbum';
