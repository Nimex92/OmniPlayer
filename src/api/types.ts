import type { VideoSyncPoint } from './videoSync.ts';
/** Tipos de la API v1, compartidos por el servidor y la web (y espejo de api/openapi.yaml). */

export interface User {
  id: string;
  email: string;
  name: string;
  role: 'admin' | 'user';
  /** Versión de la foto de perfil (ms) o null sin foto. */
  avatarVersion: number | null;
}

export interface Person {
  id: string;
  name: string;
  avatarVersion: number | null;
}

export interface MyProfile extends Person {
  email: string;
  publicPlaylistCount: number;
  playsThisMonth: number;
}

export interface UserProfile extends Person {
  publicPlaylistCount: number;
  playlists: Playlist[];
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
  /** Tiene videoclip (fase 4.5): `GET /tracks/{id}/video`, sin sonido. */
  hasVideo: boolean;
  /** Cómo va el clip respecto a la canción (desfases por tramos; ver videoSync.ts). */
  videoSync: VideoSyncPoint[] | null;
}

export interface Page<T> {
  items: T[];
  total: number;
}

export interface SearchResult {
  artists: Artist[];
  albums: Album[];
  tracks: Track[];
  people: Person[];
  playlists: Playlist[];
}

export const NO_ALBUM = 'Sin álbum';

/** Lista propia de un usuario (fase 2). `coverTrackIds`: hasta 4 carátulas para el mosaico. */
export interface PlaylistOwner {
  id: string;
  name: string;
}

export interface Playlist {
  id: string;
  name: string;
  trackCount: number;
  durationMs: number;
  coverTrackIds: string[];
  createdAt: number;
  updatedAt: number;
  owner: PlaylistOwner;
  isPublic: boolean;
  /** La tiene guardada quien pregunta (siempre false en las propias). */
  saved: boolean;
}

/** Una canción dentro de una lista; la misma canción puede estar varias veces, cada una con su `id`. */
export interface PlaylistEntry {
  id: number;
  track: Track;
  addedAt: number;
}

export interface PlaylistDetail extends Playlist {
  entries: PlaylistEntry[];
}

export type Repeat = 'off' | 'all' | 'one';

/** Lo que sonaba, para «seguir por donde iba»: `order` son índices de `tracks` e `index` la posición en `order`. */
export interface Playback {
  tracks: Track[];
  order: number[];
  index: number;
  positionMs: number;
  shuffle: boolean;
  repeat: Repeat;
  device: string | null;
  updatedAt: number;
}

/** Fase 3: un artista de fuera de la biblioteca que se parece a los tuyos (`because`: a cuáles). */
export interface DiscoverArtist {
  deezerId: number;
  name: string;
  because: string[];
}
export interface ExternalArtist {
  deezerId: number;
  name: string;
  fans: number;
}
export interface ExternalTrack {
  deezerId: number;
  title: string;
  artist: string;
  album: string;
  durationMs: number;
  /** La canción de tu biblioteca, si ya la tienes. */
  trackId: string | null;
}
export type VideoStatus = 'pending' | 'searching' | 'done' | 'none' | 'failed';
export type DownloadStatus = 'queued' | 'searching' | 'downloading' | 'tagging' | 'done' | 'failed';
export interface DownloadJob {
  id: string;
  deezerTrackId: number;
  title: string;
  artist: string;
  album: string | null;
  status: DownloadStatus;
  /** 0–100 mientras se descarga. */
  progress: number | null;
  error: string | null;
  youtubeId: string | null;
  /** La canción de la biblioteca, al terminar. */
  trackId: string | null;
  /** Ruta dentro de la música, solo si el archivo lo creó OmniPlayer (se puede borrar). */
  path: string | null;
  /** El videoclip: buscándolo, hecho, sin clip que encaje o fallido. */
  videoStatus: VideoStatus | null;
  userName: string | null;
  createdAt: number;
  finishedAt: number | null;
}
export type WishStatus = 'pending' | 'downloaded' | 'failed';
export interface WishlistItem {
  deezerTrackId: number;
  title: string;
  artist: string;
  album: string | null;
  durationMs: number | null;
  addedAt: number;
  status: WishStatus;
}
