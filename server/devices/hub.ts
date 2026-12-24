import {
  CLOSE, DEAD_AFTER_MS, MAX_CONNECTIONS_PER_USER,
  type ClientMessage, type DeviceInfo, type DeviceState, type RemoteState, type ServerMessage,
} from '../../src/api/devices.ts';
import type { Playback, Track } from '../../src/api/types.ts';
import type { SavedQueue } from '../me/playback.ts';

/**
 * Registro en memoria de los dispositivos conectados, por cuenta (fase 7). No sabe nada de `ws` ni escribe en la base de datos:
 * reparte estados y órdenes solo dentro de la cuenta que los manda.
 */

export interface DeviceConn { sessionHash: string; send(msg: ServerMessage): void; close(code: number, reason: string): void }
export interface HubDeps {
  now: () => number;
  tracks: (ids: string[]) => Track[];
  playback: (q: SavedQueue) => Playback | null;
  saved: (userId: string) => Playback | null;
  sessionValid: (sessionHash: string) => boolean;
}
export interface Hub {
  /** Mismo id: se añade a sus conexiones. Mismo id y mismo `connId`: sustituye a la vieja (que se cierra con 4002) sin `ended`. */
  join(userId: string, device: DeviceInfo, conn: DeviceConn, connId?: string): 'ok' | 'full';
  leave(userId: string, conn: DeviceConn): void; // el dispositivo sale cuando se va su última conexión
  receive(userId: string, conn: DeviceConn, msg: Exclude<ClientMessage, { type: 'hello' }>): void;
  sweep(): void;      // ping a todas; fuera (4002) las que llevan > DEAD_AFTER_MS sin mensaje; 4401 si la sesión no vale
  size(): number;     // conexiones abiertas (para el temporizador del barrido)
  view(userId: string): { devices: DeviceInfo[]; activeId: string | null; activeConn: DeviceConn | null };
}

interface ConnMeta { connId: string | undefined; lastSeen: number; lastUsed: number }
interface Device { info: DeviceInfo; conns: Map<DeviceConn, ConnMeta> }
interface Account {
  devices: Map<string, Device>;
  activeId: string | null;
  activeConn: DeviceConn | null;
  lastState: DeviceState | null;
}

const NOBODY_PLAYING = 'No hay ningún dispositivo sonando.';
const TRACKS_GONE = 'Esas canciones ya no están.';
const NOT_CONNECTED = 'Ese dispositivo ya no está conectado.';

export function makeHub(deps: HubDeps): Hub {
  const accounts = new Map<string, Account>();

  const connCount = (a: Account) => [...a.devices.values()].reduce((n, d) => n + d.conns.size, 0);
  const allConns = (a: Account) => [...a.devices.values()].flatMap((d) => [...d.conns.keys()]);
  const findConn = (a: Account, conn: DeviceConn) => {
    for (const d of a.devices.values()) {
      const meta = d.conns.get(conn);
      if (meta) return { device: d, meta };
    }
    return null;
  };

  const sendDevices = (a: Account, to: DeviceConn) =>
    to.send({ type: 'devices', devices: [...a.devices.values()].map((d) => ({ ...d.info })), activeId: a.activeId, here: to === a.activeConn });
  const broadcastDevices = (a: Account) => allConns(a).forEach((c) => sendDevices(a, c));

  const remoteState = (s: DeviceState): RemoteState => {
    const at = s.order[s.index];
    const id = at === undefined ? undefined : s.trackIds[at];
    return {
      track: id === undefined ? null : (deps.tracks([id])[0] ?? null),
      index: s.index, length: s.trackIds.length, positionMs: s.positionMs, playing: s.playing,
      shuffle: s.shuffle, repeat: s.repeat, volume: s.volume,
    };
  };
  /** El estado del activo a todas las conexiones de la cuenta menos la que suena. */
  const shareState = (a: Account, only?: DeviceConn) => {
    if (!a.activeId || !a.lastState) return;
    const msg: ServerMessage = { type: 'state', deviceId: a.activeId, state: remoteState(a.lastState) };
    for (const c of only ? [only] : allConns(a)) if (c !== a.activeConn) c.send(msg);
  };

  /** Lo último publicado, en pausa, como lo resolvería `/me/playback`. */
  const lastPlayback = (a: Account): Playback | null => {
    const s = a.lastState;
    if (!s) return null;
    const device = a.activeId ? (a.devices.get(a.activeId)?.info.name ?? null) : null;
    return deps.playback({ trackIds: s.trackIds, order: s.order, index: s.index, positionMs: s.positionMs, shuffle: s.shuffle, repeat: s.repeat, device, updatedAt: deps.now() });
  };

  /** La conexión de ese dispositivo usada más tarde. */
  const lastUsedOf = (d: Device): DeviceConn | null => {
    let best: DeviceConn | null = null;
    let at = -Infinity;
    for (const [c, meta] of d.conns) if (meta.lastUsed >= at) [best, at] = [c, meta.lastUsed];
    return best;
  };

  /** Quita la conexión del registro y avisa a las demás. No la cierra. */
  const remove = (userId: string, a: Account, conn: DeviceConn) => {
    const found = findConn(a, conn);
    if (!found) return;
    found.device.conns.delete(conn);
    const wasActive = conn === a.activeConn;
    const ended = wasActive ? lastPlayback(a) : null;
    if (!found.device.conns.size) a.devices.delete(found.device.info.id);
    if (wasActive) {
      a.activeId = null;
      a.activeConn = null;
      a.lastState = null;
    }
    if (!a.devices.size) {
      accounts.delete(userId);
      return;
    }
    broadcastDevices(a);
    if (wasActive) for (const c of allConns(a)) c.send({ type: 'ended', playback: ended });
  };

  const command = (a: Account, from: DeviceConn, cmd: Extract<ClientMessage, { type: 'command' }>['command']) => {
    const active = a.activeId ? a.devices.get(a.activeId) : undefined;
    // La conexión activa (la que suena, o la que recibió el traspaso), esté sonando o en pausa; la usada más tarde solo si ya no está.
    const target = a.activeConn ?? (active ? lastUsedOf(active) : null);
    if (!target) return from.send({ type: 'error', message: NOBODY_PLAYING });
    if (cmd.kind !== 'playQueue') return target.send({ type: 'command', command: cmd });
    const tracks = deps.tracks(cmd.trackIds);
    if (!tracks.length) return from.send({ type: 'error', message: TRACKS_GONE });
    // La elegida, o la siguiente que quede si ya no está.
    const kept = new Set(tracks.map((t) => t.id));
    const index = Math.min(cmd.trackIds.slice(0, cmd.index).filter((id) => kept.has(id)).length, tracks.length - 1);
    target.send({ type: 'command', command: { kind: 'playQueue', tracks, index, shuffle: cmd.shuffle } });
  };

  const transfer = (userId: string, a: Account, from: DeviceConn, to: string) => {
    const d = a.devices.get(to);
    if (!d) return from.send({ type: 'error', message: NOT_CONNECTED });
    if (a.activeId === to) return;
    const target = lastUsedOf(d)!;
    const playback = a.lastState ? lastPlayback(a) : deps.saved(userId);
    const play = a.lastState?.playing ?? false;
    a.activeId = to;
    a.activeConn = target;
    broadcastDevices(a);
    target.send({ type: 'takeover', playback, play });
  };

  return {
    join(userId, device, conn, connId) {
      let a = accounts.get(userId);
      if (!a) {
        a = { devices: new Map(), activeId: null, activeConn: null, lastState: null };
        accounts.set(userId, a);
      }
      const existing = a.devices.get(device.id);
      const old = connId === undefined || !existing ? undefined : [...existing.conns].find(([, m]) => m.connId === connId)?.[0];
      if (!old && connCount(a) >= MAX_CONNECTIONS_PER_USER) return 'full';
      const now = deps.now();
      const d = existing ?? { info: device, conns: new Map() };
      d.info = { ...device };
      a.devices.set(device.id, d);
      if (old) {
        d.conns.delete(old);
        if (a.activeConn === old) a.activeConn = conn;
      }
      d.conns.set(conn, { connId, lastSeen: now, lastUsed: now });
      if (old) old.close(CLOSE.dead, 'Sustituida por una conexión nueva');
      broadcastDevices(a);
      shareState(a, conn);
      return 'ok';
    },

    leave(userId, conn) {
      const a = accounts.get(userId);
      if (a) remove(userId, a, conn);
    },

    receive(userId, conn, msg) {
      const a = accounts.get(userId);
      const found = a && findConn(a, conn);
      if (!a || !found) return;
      const now = deps.now();
      found.meta.lastSeen = now;
      switch (msg.type) {
        case 'state':
          found.meta.lastUsed = now;
          if (conn === a.activeConn) {
            a.lastState = msg.state;
            shareState(a);
          } else if (msg.state.playing) {
            a.activeId = found.device.info.id;
            a.activeConn = conn;
            a.lastState = msg.state;
            broadcastDevices(a);
            shareState(a);
          }
          return;
        case 'progress':
          if (conn === a.activeConn && a.lastState) {
            a.lastState = { ...a.lastState, positionMs: msg.positionMs, playing: msg.playing };
            shareState(a);
          }
          return;
        case 'command':
          command(a, conn, msg.command);
          found.meta.lastUsed = now;
          return;
        case 'transfer':
          found.meta.lastUsed = now;
          transfer(userId, a, conn, msg.to);
          return;
        case 'rename':
          found.meta.lastUsed = now;
          found.device.info = { ...found.device.info, name: msg.name };
          broadcastDevices(a);
          return;
        case 'pong':
          return;
      }
    },

    sweep() {
      const now = deps.now();
      // Primero se apuntan las que sobran y luego se quitan, para no tocar los mapas mientras se recorren.
      const out: { userId: string; a: Account; c: DeviceConn; code: number }[] = [];
      for (const [userId, a] of accounts) {
        for (const d of a.devices.values()) {
          for (const [c, meta] of d.conns) {
            const code = !deps.sessionValid(c.sessionHash) ? CLOSE.unauthorized : now - meta.lastSeen > DEAD_AFTER_MS ? CLOSE.dead : null;
            if (code !== null) out.push({ userId, a, c, code });
          }
        }
      }
      for (const { userId, a, c, code } of out) {
        remove(userId, a, c);
        c.close(code, code === CLOSE.unauthorized ? 'La sesión ya no vale' : 'Sin respuesta');
      }
      for (const a of accounts.values()) for (const c of allConns(a)) c.send({ type: 'ping' });
    },

    size() {
      let n = 0;
      for (const a of accounts.values()) n += connCount(a);
      return n;
    },

    view(userId) {
      const a = accounts.get(userId);
      if (!a) return { devices: [], activeId: null, activeConn: null };
      return { devices: [...a.devices.values()].map((d) => ({ ...d.info })), activeId: a.activeId, activeConn: a.activeConn };
    },
  };
}
