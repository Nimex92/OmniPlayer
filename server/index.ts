import { serve } from '@hono/node-server';
import { loadConfig } from './config.ts';
import { openDatabase } from './db.ts';
import { createApp } from './app.ts';
import { bootstrapAdmin } from './auth.ts';

/**
 * Servidor de OmniPlayer. Variables de entorno: ver server/config.ts y README.md.
 */
const config = loadConfig(process.env);
const db = openDatabase(config.dbPath);

const boot = bootstrapAdmin(db, config);
if (boot.inviteUrl) console.log(`Primer administrador: crea tu cuenta en ${boot.inviteUrl}`);

const app = createApp({ db, config });
serve({ fetch: app.fetch, port: config.port }, (info) => console.log(`OmniPlayer API en el puerto ${info.port}`));
