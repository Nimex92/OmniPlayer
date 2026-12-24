import { serve } from '@hono/node-server';
import { loadConfig } from './config.ts';
import { openDatabase } from './db.ts';
import { createApp } from './app.ts';
import { bootstrapAdmin } from './auth.ts';
import { scanLibrary } from './scanner/scan.ts';
import { cleanStaleUploads } from './admin/uploads.ts';
import { makeDeezer } from './recs/deezer.ts';
import { artistRowsOf } from './library/routes.ts';
import { installYtdlp } from './downloads/install.ts';
import { makeYtdlp } from './downloads/ytdlp.ts';
import { makeWss } from './devices/socket.ts';

/**
 * Servidor de OmniPlayer. Variables de entorno: ver server/config.ts y README.md.
 */
const config = loadConfig(process.env);
const db = openDatabase(config.dbPath);

const boot = bootstrapAdmin(db, config);
if (boot.inviteUrl) console.log(`Primer administrador: crea tu cuenta en ${boot.inviteUrl}`);

const deezer = config.deezerApi ? makeDeezer(db, { base: config.deezerApi, dir: config.deezerDir }) : null;
let warming = false;
/** Tras cada escaneo, en segundo plano: ids de Deezer y parecidos de los artistas que falten (para no esperar luego). */
const warmUp = () => {
  if (!deezer || warming) return;
  warming = true;
  void deezer
    .warmUp(artistRowsOf(db).map((a) => a.name))
    .catch((e) => console.error('Deezer:', e))
    .finally(() => (warming = false));
};

const scan = async () => {
  const r = await scanLibrary(db, config);
  warmUp();
  console.log(`Biblioteca: ${r.added} nuevas, ${r.updated} actualizadas, ${r.removed} quitadas, ${r.problems} con problemas (${r.durationMs} ms)`);
  return r;
};
const scanQuietly = () => void scan().catch((e) => console.error('No se ha podido escanear la biblioteca:', e));
scanQuietly();
void cleanStaleUploads(config);
setInterval(scanQuietly, 60 * 60_000).unref();

// yt-dlp: YouTube lo rompe a menudo, así que se actualiza al arrancar y una vez al día (las descargas también lo
// actualizan si fallan). Si YTDLP_BIN apunta a otro sitio, se usa tal cual.
const ytdlp = config.ytdlpBin ? makeYtdlp({ bin: config.ytdlpBin }) : null;
if (ytdlp && config.ytdlpBin) {
  const bin = config.ytdlpBin;
  const update = () => void ytdlp.update().catch((e: Error) => console.error('No se ha podido actualizar yt-dlp:', e.message));
  void installYtdlp(bin)
    .then((ok) => {
      if (!ok) return console.error(`No hay yt-dlp en ${bin}: las descargas fallarán.`);
      update();
      setInterval(update, 24 * 60 * 60_000).unref();
    })
    .catch((e) => console.error('No se ha podido preparar yt-dlp:', e));
}

const app = createApp({ db, config, scan, deezer, ytdlp });
serve({ fetch: app.fetch, port: config.port, websocket: { server: makeWss() } }, (info) => console.log(`OmniPlayer API en el puerto ${info.port}`));
