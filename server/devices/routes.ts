import { Hono, type MiddlewareHandler } from 'hono';
import { upgradeWebSocket } from '@hono/node-server';
import type { AppEnv, Auth } from '../auth.ts';
import { HttpError } from '../http.ts';
import { CLOSE, RATE_LIMIT } from '../../src/api/devices.ts';
import type { DeviceConn, Hub } from './hub.ts';
import { parseClientMessage } from './protocol.ts';

/** `GET /devices/socket`: el canal de dispositivos (fase 7). Autentica, comprueba el origen y une cada conexión al hub. */

export interface DeviceRouteOptions {
  /** Tiempo para mandar el `hello` antes de cerrar con 4001. */
  helloTimeoutMs: number;
  /** Cada cuánto barre el hub (ping, muertas, sesiones caducadas), solo mientras haya conexiones. */
  sweepEveryMs: number;
}

const INVALID = 'Mensaje no válido.';

const hostOf = (origin: string): string | null => {
  try {
    return new URL(origin).host;
  } catch {
    return null;
  }
};

/** Con cookie, otra web podría abrir el canal en nombre del usuario: si hay `Origin`, tiene que ser este mismo sitio. La app de Android no lo manda. */
const sameOrigin: MiddlewareHandler<AppEnv> = async (c, next) => {
  const origin = c.req.header('origin');
  if (origin !== undefined && hostOf(origin) !== c.req.header('host')) throw new HttpError(403, 'Origen no permitido.');
  await next();
};

export function deviceRoutes(hub: Hub, auth: Auth, opts: DeviceRouteOptions): Hono<AppEnv> {
  let sweeper: ReturnType<typeof setInterval> | null = null;
  const sweep = () => {
    hub.sweep();
    if (hub.size() === 0 && sweeper) {
      clearInterval(sweeper);
      sweeper = null;
    }
  };
  const startSweeping = () => {
    if (sweeper) return;
    sweeper = setInterval(sweep, opts.sweepEveryMs);
    sweeper.unref();
  };

  const r = new Hono<AppEnv>();
  r.get(
    '/devices/socket',
    auth.requireUser,
    sameOrigin,
    upgradeWebSocket((c) => {
      const userId = c.get('user').id;
      const sessionHash = c.get('sessionHash');
      /** La conexión ya unida al hub (tras un `hello` válido). */
      let conn: DeviceConn | null = null;
      let helloTimer: ReturnType<typeof setTimeout> | undefined;
      /** Momentos de los últimos mensajes, para el límite de `RATE_LIMIT`. */
      const hits: number[] = [];

      return {
        onOpen(_e, ws) {
          helloTimer = setTimeout(() => {
            if (!conn) ws.close(CLOSE.protocol, 'Falta el hello');
          }, opts.helloTimeoutMs);
        },
        onMessage(e, ws) {
          if (ws.readyState !== 1) return; // ya se está cerrando
          const now = Date.now();
          while (hits.length && now - hits[0]! >= RATE_LIMIT.perMs) hits.shift();
          if (hits.push(now) > RATE_LIMIT.messages) return ws.close(CLOSE.tooMany, 'Demasiados mensajes');

          const msg = typeof e.data === 'string' ? parseClientMessage(e.data) : null;
          if (!conn) {
            if (msg?.type !== 'hello') return ws.close(CLOSE.protocol, 'Lo primero tiene que ser un hello');
            clearTimeout(helloTimer);
            const joining: DeviceConn = {
              sessionHash,
              send: (m) => {
                if (ws.readyState === 1) ws.send(JSON.stringify(m));
              },
              close: (code, reason) => ws.close(code, reason),
            };
            if (hub.join(userId, msg.device, joining, msg.conn) === 'full') return ws.close(CLOSE.full, 'Demasiadas conexiones abiertas.');
            conn = joining;
            startSweeping();
            return;
          }
          // Un segundo `hello` tampoco vale: el dispositivo se cambia de nombre con `rename`.
          if (!msg || msg.type === 'hello') return conn.send({ type: 'error', message: INVALID });
          hub.receive(userId, conn, msg);
        },
        onClose() {
          clearTimeout(helloTimer);
          // Si el hub ya la quitó (sustituida o barrida), `leave` no hace nada.
          if (conn) hub.leave(userId, conn);
          conn = null;
        },
      };
    }),
  );
  return r;
}
