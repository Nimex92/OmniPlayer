import { mkdirSync } from 'node:fs';
import { join, resolve } from 'node:path';

export interface Config {
  port: number;
  /** Carpeta de la música (en el contenedor, /music). Solo se escribe en ella al subir archivos nuevos. */
  musicDir: string;
  /** Carpeta de datos propios: base de datos, cachés, subidas a medias y copias. */
  dataDir: string;
  dbPath: string;
  transcodeDir: string;
  coverDir: string;
  uploadDir: string;
  backupDir: string;
  publicUrl: string;
  adminEmail?: string;
  adminPassword?: string;
  /** Redes de casa (CIDR IPv4): desde ellas «Automática» sirve el original. */
  homeNetworks: string[];
  /** IP pública de casa; si falta, se averigua sola (ver stream/quality.ts). */
  homePublicIp?: string;
  /** API de Deezer para recomendaciones de fuera (DEEZER_API; «off» la apaga). */
  deezerApi: string | null;
  /** Fotos y fragmentos de Deezer. */
  deezerDir: string;
  /** yt-dlp para descargar de YouTube (YTDLP_BIN; «off» apaga las descargas). Por defecto, el que se actualiza en DATA_DIR/bin. */
  ytdlpBin: string | null;
  /** Descargas a medias. */
  downloadsDir: string;
  /** Videoclips (fuera de la carpeta de música, para que Jellyfin no los vea). */
  videosDir: string;
  /** Fotos de perfil (una por persona, cuadrada de 512 px en JPEG). */
  avatarDir: string;
}

/** Lee la configuración del entorno y crea el árbol de carpetas de DATA_DIR si falta. */
export function loadConfig(env: NodeJS.ProcessEnv): Config {
  const dataDir = resolve(env.DATA_DIR ?? '/data');
  const sub = (p: string) => {
    const dir = join(dataDir, p);
    mkdirSync(dir, { recursive: true });
    return dir;
  };
  const config: Config = {
    port: Number(env.PORT ?? 3000),
    musicDir: resolve(env.MUSIC_DIR ?? '/music'),
    dataDir,
    dbPath: join(sub('db'), 'omniplayer.db'),
    transcodeDir: sub('cache/transcodes'),
    coverDir: sub('cache/covers'),
    uploadDir: sub('uploads'),
    backupDir: sub('backups'),
    publicUrl: (env.PUBLIC_URL ?? 'http://localhost:5173').replace(/\/+$/, ''),
    deezerApi: env.DEEZER_API === 'off' ? null : (env.DEEZER_API ?? 'https://api.deezer.com').replace(/\/+$/, ''),
    deezerDir: sub('cache/deezer'),
    ytdlpBin: env.YTDLP_BIN === 'off' ? null : (env.YTDLP_BIN ?? join(dataDir, 'bin', 'yt-dlp')),
    downloadsDir: sub('tmp/downloads'),
    videosDir: sub('videos'),
    avatarDir: sub('avatars'),
    homeNetworks: (env.HOME_NETWORKS ?? '192.168.1.0/24').split(',').map((s) => s.trim()).filter(Boolean),
  };
  if (env.ADMIN_EMAIL?.trim()) config.adminEmail = env.ADMIN_EMAIL.trim().toLowerCase();
  if (env.ADMIN_PASSWORD) config.adminPassword = env.ADMIN_PASSWORD;
  if (env.HOME_PUBLIC_IP?.trim()) config.homePublicIp = env.HOME_PUBLIC_IP.trim();
  return config;
}
