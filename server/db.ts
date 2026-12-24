import { DatabaseSync } from 'node:sqlite';

export type Role = 'admin' | 'user';

export interface UserRow {
  id: string;
  email: string;
  name: string;
  role: Role;
  password_hash: string | null;
  disabled: number;
  created_at: number;
  last_login_at: number | null;
  avatar_updated_at: number | null;
}

/** Migraciones en orden: cada una se aplica una sola vez (`PRAGMA user_version`). */
export const MIGRATIONS = [
  `CREATE TABLE users (
     id TEXT PRIMARY KEY,
     email TEXT NOT NULL UNIQUE COLLATE NOCASE,
     name TEXT NOT NULL,
     role TEXT NOT NULL CHECK (role IN ('admin', 'user')),
     password_hash TEXT,
     disabled INTEGER NOT NULL DEFAULT 0,
     created_at INTEGER NOT NULL,
     last_login_at INTEGER
   );
   CREATE TABLE sessions (
     token_hash TEXT PRIMARY KEY,
     user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
     created_at INTEGER NOT NULL,
     last_seen_at INTEGER NOT NULL,
     expires_at INTEGER NOT NULL,
     user_agent TEXT
   );
   CREATE INDEX sessions_user ON sessions(user_id);
   CREATE TABLE invites (
     token_hash TEXT PRIMARY KEY,
     email TEXT NOT NULL COLLATE NOCASE,
     role TEXT NOT NULL CHECK (role IN ('admin', 'user')),
     created_by TEXT REFERENCES users(id) ON DELETE SET NULL,
     created_at INTEGER NOT NULL,
     expires_at INTEGER NOT NULL
   );
   -- Lo leído del archivo. El id es el MD5 del flujo de audio (sin etiquetas).
   CREATE TABLE tracks (
     id TEXT PRIMARY KEY,
     available INTEGER NOT NULL DEFAULT 1,
     title TEXT, artist TEXT, album_artist TEXT, album TEXT,
     track_no INTEGER, disc_no INTEGER, year INTEGER, genre TEXT,
     duration_ms INTEGER, codec TEXT, bitrate INTEGER, sample_rate INTEGER,
     has_cover INTEGER NOT NULL DEFAULT 0,
     problem TEXT,
     added_at INTEGER NOT NULL,
     updated_at INTEGER NOT NULL
   );
   -- Correcciones (fase 4): se superponen a lo leído; nunca se escriben en los archivos.
   CREATE TABLE track_overrides (
     track_id TEXT PRIMARY KEY REFERENCES tracks(id) ON DELETE CASCADE,
     title TEXT, artist TEXT, album_artist TEXT, album TEXT,
     track_no INTEGER, disc_no INTEGER, year INTEGER, genre TEXT
   );
   CREATE TABLE files (
     path TEXT PRIMARY KEY,
     track_id TEXT REFERENCES tracks(id) ON DELETE SET NULL,
     size INTEGER NOT NULL,
     mtime_ms INTEGER NOT NULL,
     scanned_at INTEGER NOT NULL,
     problem TEXT
   );
   CREATE INDEX files_track ON files(track_id);
   CREATE VIEW tracks_view AS
     SELECT t.rowid AS rowid, t.id, t.available,
       COALESCE(o.title, t.title) AS title,
       COALESCE(o.artist, t.artist) AS artist,
       COALESCE(o.album_artist, t.album_artist) AS album_artist,
       COALESCE(o.album, t.album) AS album,
       COALESCE(o.track_no, t.track_no) AS track_no,
       COALESCE(o.disc_no, t.disc_no) AS disc_no,
       COALESCE(o.year, t.year) AS year,
       COALESCE(o.genre, t.genre) AS genre,
       t.duration_ms, t.codec, t.bitrate, t.sample_rate, t.has_cover, t.problem, t.added_at, t.updated_at,
       lower(COALESCE(o.album_artist, t.album_artist, o.artist, t.artist, '')) AS artist_key,
       lower(COALESCE(o.album_artist, t.album_artist, o.artist, t.artist, '')) || char(31) || lower(COALESCE(o.album, t.album, '')) AS album_key
     FROM tracks t LEFT JOIN track_overrides o ON o.track_id = t.id;
   CREATE TABLE plays (
     id INTEGER PRIMARY KEY,
     user_id TEXT REFERENCES users(id) ON DELETE SET NULL,
     track_id TEXT NOT NULL,
     started_at INTEGER NOT NULL,
     ms_played INTEGER NOT NULL DEFAULT 0,
     completed INTEGER NOT NULL DEFAULT 0,
     client TEXT NOT NULL
   );
   CREATE INDEX plays_user ON plays(user_id, started_at);
   -- Índice de búsqueda; rowid = tracks.rowid. Sin contenido propio: lo mantiene el escáner.
   CREATE VIRTUAL TABLE tracks_fts USING fts5(title, artist, album, content='', contentless_delete=1, tokenize='unicode61 remove_diacritics 2');
   CREATE TABLE meta (key TEXT PRIMARY KEY, value TEXT NOT NULL);`,
  // Fase 2: me gusta, listas propias y «seguir por donde iba». Todo se borra con el usuario.
  `CREATE TABLE likes (
     user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
     track_id TEXT NOT NULL,
     liked_at INTEGER NOT NULL,
     PRIMARY KEY (user_id, track_id)
   );
   CREATE INDEX likes_recent ON likes(user_id, liked_at);
   CREATE TABLE playlists (
     id TEXT PRIMARY KEY,
     user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
     name TEXT NOT NULL,
     created_at INTEGER NOT NULL,
     updated_at INTEGER NOT NULL
   );
   CREATE INDEX playlists_user ON playlists(user_id);
   CREATE TABLE playlist_entries (
     id INTEGER PRIMARY KEY,
     playlist_id TEXT NOT NULL REFERENCES playlists(id) ON DELETE CASCADE,
     track_id TEXT NOT NULL,
     position INTEGER NOT NULL,
     added_at INTEGER NOT NULL
   );
   CREATE INDEX playlist_entries_list ON playlist_entries(playlist_id, position);
   CREATE TABLE playback (
     user_id TEXT PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
     track_ids TEXT NOT NULL,
     play_order TEXT NOT NULL,
     idx INTEGER NOT NULL,
     position_ms INTEGER NOT NULL,
     shuffle INTEGER NOT NULL,
     repeat TEXT NOT NULL,
     device TEXT,
     updated_at INTEGER NOT NULL
   );`,
  // Fase 3: caché de Deezer (artistas parecidos y música de fuera) y lista de deseos (la fase 4 la descargará).
  `CREATE TABLE deezer_artists (
     name_key TEXT PRIMARY KEY,
     deezer_id INTEGER,
     checked_at INTEGER NOT NULL
   );
   CREATE TABLE deezer_cache (
     key TEXT PRIMARY KEY,
     body TEXT NOT NULL,
     fetched_at INTEGER NOT NULL
   );
   CREATE TABLE wishlist (
     user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
     deezer_track_id INTEGER NOT NULL,
     title TEXT NOT NULL,
     artist TEXT NOT NULL,
     album TEXT,
     duration_ms INTEGER,
     added_at INTEGER NOT NULL,
     status TEXT NOT NULL DEFAULT 'pending' CHECK (status IN ('pending', 'downloaded', 'failed')),
     PRIMARY KEY (user_id, deezer_track_id)
   );`,
  // Fase 4: descargar de YouTube al darle al play. Sustituye a la lista de deseos.
  // path: solo si el archivo lo creó OmniPlayer (lo único que se puede borrar desde la web).
  `DROP TABLE wishlist;
   CREATE TABLE downloads (
     id TEXT PRIMARY KEY,
     deezer_track_id INTEGER NOT NULL,
     title TEXT NOT NULL,
     artist TEXT NOT NULL,
     album TEXT,
     user_id TEXT REFERENCES users(id) ON DELETE SET NULL,
     status TEXT NOT NULL CHECK (status IN ('queued', 'searching', 'downloading', 'tagging', 'done', 'failed')),
     error TEXT,
     youtube_id TEXT,
     track_id TEXT,
     path TEXT,
     created_at INTEGER NOT NULL,
     finished_at INTEGER
   );
   CREATE INDEX downloads_deezer ON downloads (deezer_track_id);`,
  // Fase 4.5: videoclips de lo descargado (sin sonido, fuera de la carpeta de música). `sync`: desfases respecto al
  // audio por tramos (JSON de src/api/videoSync.ts); `offset_ms`, el del principio.
  `CREATE TABLE videos (
     track_id TEXT PRIMARY KEY REFERENCES tracks(id) ON DELETE CASCADE,
     youtube_id TEXT NOT NULL,
     path TEXT NOT NULL,
     offset_ms INTEGER NOT NULL,
     sync TEXT NOT NULL,
     width INTEGER,
     height INTEGER,
     bytes INTEGER NOT NULL,
     created_at INTEGER NOT NULL
   );
   ALTER TABLE downloads ADD COLUMN video_status TEXT CHECK (video_status IN ('pending', 'searching', 'done', 'none', 'failed'));
   DROP VIEW tracks_view;
   CREATE VIEW tracks_view AS
     SELECT t.rowid AS rowid, t.id, t.available,
       COALESCE(o.title, t.title) AS title,
       COALESCE(o.artist, t.artist) AS artist,
       COALESCE(o.album_artist, t.album_artist) AS album_artist,
       COALESCE(o.album, t.album) AS album,
       COALESCE(o.track_no, t.track_no) AS track_no,
       COALESCE(o.disc_no, t.disc_no) AS disc_no,
       COALESCE(o.year, t.year) AS year,
       COALESCE(o.genre, t.genre) AS genre,
       t.duration_ms, t.codec, t.bitrate, t.sample_rate, t.has_cover, t.problem, t.added_at, t.updated_at,
       (SELECT v.sync FROM videos v WHERE v.track_id = t.id) AS video_sync,
       lower(COALESCE(o.album_artist, t.album_artist, o.artist, t.artist, '')) AS artist_key,
       lower(COALESCE(o.album_artist, t.album_artist, o.artist, t.artist, '')) || char(31) || lower(COALESCE(o.album, t.album, '')) AS album_key
     FROM tracks t LEFT JOIN track_overrides o ON o.track_id = t.id;`,
  // Fase 5: la app de Android reenvía escuchas pendientes; `client_play_id` (lo genera el cliente) evita duplicarlas.
  `ALTER TABLE plays ADD COLUMN client_play_id TEXT;
   CREATE UNIQUE INDEX plays_client ON plays(user_id, client_play_id) WHERE client_play_id IS NOT NULL;`,
  // Fase 6: foto de perfil (`avatar_updated_at` hace de versión), listas públicas (todas empiezan privadas) y listas guardadas de otros.
  `ALTER TABLE users ADD COLUMN avatar_updated_at INTEGER;
   ALTER TABLE playlists ADD COLUMN is_public INTEGER NOT NULL DEFAULT 0;
   CREATE TABLE saved_playlists (
     user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
     playlist_id TEXT NOT NULL REFERENCES playlists(id) ON DELETE CASCADE,
     saved_at INTEGER NOT NULL,
     PRIMARY KEY (user_id, playlist_id)
   );
   CREATE INDEX saved_playlists_list ON saved_playlists(playlist_id);
   CREATE INDEX playlists_public ON playlists(is_public) WHERE is_public = 1;`,
];

export function openDatabase(path: string): DatabaseSync {
  const db = new DatabaseSync(path);
  db.exec('PRAGMA journal_mode = WAL; PRAGMA foreign_keys = ON; PRAGMA busy_timeout = 5000;');
  const { user_version: version } = db.prepare('PRAGMA user_version').get() as { user_version: number };
  for (let i = version; i < MIGRATIONS.length; i++) {
    db.exec('BEGIN');
    try {
      db.exec(MIGRATIONS[i]!);
      db.exec(`PRAGMA user_version = ${i + 1}`);
      db.exec('COMMIT');
    } catch (e) {
      db.exec('ROLLBACK');
      throw e;
    }
  }
  return db;
}
