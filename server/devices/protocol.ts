import type { ClientMessage, Command, DeviceInfo, DeviceKind, DeviceState } from '../../src/api/devices.ts';
import type { Repeat } from '../../src/api/types.ts';

/** Lo que llega por el socket se valida aquí; lo que no cuadra es `null` (y la conexión decide qué hacer). */

const MAX_QUEUE = 1000;
const MAX_POSITION_MS = 24 * 3_600_000;
const ID = /^[A-Za-z0-9-]{8,64}$/;
const REPEATS: readonly Repeat[] = ['off', 'all', 'one'];
const KINDS: readonly DeviceKind[] = ['computer', 'phone'];

type Obj = Record<string, unknown>;
const isObj = (v: unknown): v is Obj => typeof v === 'object' && v !== null && !Array.isArray(v);
const isBool = (v: unknown): v is boolean => typeof v === 'boolean';
const isId = (v: unknown): v is string => typeof v === 'string' && ID.test(v);
const isIndex = (v: unknown, length: number): v is number => Number.isInteger(v) && (v as number) >= 0 && (v as number) < length;
const isPosition = (v: unknown): v is number => typeof v === 'number' && Number.isFinite(v) && v >= 0 && v <= MAX_POSITION_MS;
const isVolume = (v: unknown): v is number => typeof v === 'number' && Number.isFinite(v) && v >= 0 && v <= 1;
const isRepeat = (v: unknown): v is Repeat => REPEATS.includes(v as Repeat);

/** Nombre de dispositivo recortado, 1–60 caracteres; si no, `null`. */
function name(v: unknown): string | null {
  if (typeof v !== 'string') return null;
  const n = v.trim();
  return n.length >= 1 && n.length <= 60 ? n : null;
}

function trackIds(v: unknown): string[] | null {
  if (!Array.isArray(v) || v.length === 0 || v.length > MAX_QUEUE) return null;
  return v.every((x) => typeof x === 'string' && x.length >= 1 && x.length <= 64) ? (v as string[]) : null;
}

function device(v: unknown): DeviceInfo | null {
  if (!isObj(v) || !isId(v.id) || !KINDS.includes(v.kind as DeviceKind)) return null;
  const n = name(v.name);
  return n === null ? null : { id: v.id, name: n, kind: v.kind as DeviceKind };
}

function state(v: unknown): DeviceState | null {
  if (!isObj(v)) return null;
  const ids = trackIds(v.trackIds);
  if (!ids || !Array.isArray(v.order) || v.order.length !== ids.length) return null;
  const order = v.order as unknown[];
  if (!order.every((i) => isIndex(i, ids.length)) || new Set(order).size !== order.length) return null;
  if (!isIndex(v.index, ids.length) || !isPosition(v.positionMs) || !isBool(v.playing) || !isBool(v.shuffle) || !isRepeat(v.repeat) || !isVolume(v.volume)) return null;
  return {
    trackIds: ids, order: order as number[], index: v.index, positionMs: Math.floor(v.positionMs),
    playing: v.playing, shuffle: v.shuffle, repeat: v.repeat, volume: v.volume,
  };
}

function command(v: unknown): Command | null {
  if (!isObj(v)) return null;
  switch (v.kind) {
    case 'play':
    case 'pause':
    case 'next':
    case 'prev':
      return { kind: v.kind };
    case 'seek':
      return isPosition(v.positionMs) ? { kind: 'seek', positionMs: Math.floor(v.positionMs) } : null;
    case 'playQueue': {
      const ids = trackIds(v.trackIds);
      if (!ids || !isIndex(v.index, ids.length) || !isBool(v.shuffle)) return null;
      return { kind: 'playQueue', trackIds: ids, index: v.index, shuffle: v.shuffle };
    }
    case 'shuffle':
      return isBool(v.on) ? { kind: 'shuffle', on: v.on } : null;
    case 'repeat':
      return isRepeat(v.mode) ? { kind: 'repeat', mode: v.mode } : null;
    case 'volume':
      return isVolume(v.value) ? { kind: 'volume', value: v.value } : null;
    default:
      return null;
  }
}

export function parseClientMessage(raw: string): ClientMessage | null {
  let m: unknown;
  try {
    m = JSON.parse(raw);
  } catch {
    return null;
  }
  if (!isObj(m)) return null;
  switch (m.type) {
    case 'hello': {
      const d = device(m.device);
      if (!d) return null;
      if (m.conn === undefined) return { type: 'hello', device: d };
      return isId(m.conn) ? { type: 'hello', device: d, conn: m.conn } : null;
    }
    case 'state': {
      const s = state(m.state);
      return s && { type: 'state', state: s };
    }
    case 'progress':
      return isPosition(m.positionMs) && isBool(m.playing) ? { type: 'progress', positionMs: Math.floor(m.positionMs), playing: m.playing } : null;
    case 'command': {
      const c = command(m.command);
      return c && { type: 'command', command: c };
    }
    case 'transfer':
      return isId(m.to) ? { type: 'transfer', to: m.to } : null;
    case 'rename': {
      const n = name(m.name);
      return n === null ? null : { type: 'rename', name: n };
    }
    case 'pong':
      return { type: 'pong' };
    default:
      return null;
  }
}
