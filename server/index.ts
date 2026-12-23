import { serve } from '@hono/node-server';
import { loadConfig } from './config.ts';
import { openDatabase } from './db.ts';
import { createApp } from './app.ts';
import { bootstrapAdmin } from './auth.ts';
import { scanLibrary } from './scanner/scan.ts';
import { cleanStaleUploads } from './admin/uploads.ts';

/**
 * Servidor de OmniPlayer. Variables de entorno: ver server/config.ts y README.md.
 */
const config = loadConfig(process.env);
const db = openDatabase(config.dbPath);

const boot = bootstrapAdmin(db, config);
if (boot.inviteUrl) console.log(`Primer administrador: crea tu cuenta en ${boot.inviteUrl}`);

const scan = async () => {
  const r = await scanLibrary(db, config);
  console.log(`Biblioteca: ${r.added} nuevas, ${r.updated} actualizadas, ${r.removed} quitadas, ${r.problems} con problemas (${r.durationMs} ms)`);
  return r;
};
const scanQuietly = () => void scan().catch((e) => console.error('No se ha podido escanear la biblioteca:', e));
scanQuietly();
void cleanStaleUploads(config);
setInterval(scanQuietly, 60 * 60_000).unref();

const app = createApp({ db, config, scan });
serve({ fetch: app.fetch, port: config.port }, (info) => console.log(`OmniPlayer API en el puerto ${info.port}`));
