import type { Command, DeviceInfo, DeviceState, RemoteState } from '../api/devices.ts';
import type { Track } from '../api/types.ts';
import type { Queue } from './queue.ts';
import { deviceLabel, snapshot } from './snapshot.ts';

const ID = /^[A-Za-z0-9-]{8,64}$/;
const MAX_QUEUE = 1000;

/** Lee un id guardado o crea uno nuevo (UUID) y lo guarda. */
function storedId(key: string, storage: Storage): string {
  const saved = storage.getItem(key);
  if (saved && ID.test(saved)) return saved;
  const id = crypto.randomUUID();
  storage.setItem(key, id);
  return id;
}

/** Id de este navegador: lo comparten todas sus pestañas y no cambia nunca. */
export function deviceId(storage: Storage = localStorage): string {
  return storedId('op.deviceId', storage);
}

/** Id de esta pestaña (va en cada `hello` como `conn`): al reconectar, el servidor sustituye la conexión vieja. */
export function connId(storage: Storage = sessionStorage): string {
  return storedId('op.connId', storage);
}

const cleanName = (raw: string | null): string | null => {
  const name = raw?.trim() ?? '';
  return name.length >= 1 && name.length <= 60 ? name : null;
};

/** El nombre que le ha puesto el usuario o, si no, «Chrome en Linux». */
export function deviceName(ua: string, storage: Storage = localStorage): string {
  return cleanName(storage.getItem('op.deviceName')) ?? deviceLabel(ua);
}

/** Guarda el nombre recortado si tiene entre 1 y 60 caracteres; si no, no toca nada y devuelve null. */
export function saveDeviceName(raw: string, storage: Storage = localStorage): string | null {
  const name = cleanName(raw);
  if (name) storage.setItem('op.deviceName', name);
  return name;
}

export function deviceInfo(ua: string, id: string, storage: Storage = localStorage): DeviceInfo {
  return { id, name: deviceName(ua, storage), kind: /iPhone|Android/.test(ua) ? 'phone' : 'computer' };
}

/** Orden de poner otra cola en el que suena; si pasa de 1000, la misma ventana que `snapshot()` (200 antes como mucho). */
export function playQueueCommand(tracks: Track[], startIndex: number, shuffle: boolean): Command {
  const from = tracks.length > MAX_QUEUE ? Math.min(Math.max(0, startIndex - 200), tracks.length - MAX_QUEUE) : 0;
  const trackIds = tracks.slice(from, from + MAX_QUEUE).map((t) => t.id);
  return { kind: 'playQueue', trackIds, index: startIndex - from, shuffle };
}

/** Lo que publica el que suena: la cola como en `snapshot()`, más si suena y el volumen. */
export function deviceStateOf(queue: Queue | null, positionMs: number, playing: boolean, volume: number): DeviceState | null {
  const s = snapshot(queue, positionMs, '');
  if (!s) return null;
  return { trackIds: s.trackIds, order: s.order, index: s.index, positionMs: s.positionMs, playing, shuffle: s.shuffle, repeat: s.repeat, volume };
}

/** Cola de una sola canción para pintar los mandos, con el aleatorio y la repetición del que suena. */
export function remoteQueue(s: RemoteState): Queue | null {
  if (!s.track) return null;
  return { tracks: [s.track], order: [0], index: 0, shuffle: s.shuffle, repeat: s.repeat };
}

/** Posición estimada del que suena: avanza desde que llegó el estado si está sonando, sin pasar de la duración. */
export function positionNow(s: RemoteState, receivedAt: number, now: number): number {
  const at = s.playing ? s.positionMs + Math.max(0, now - receivedAt) : s.positionMs;
  const duration = s.track?.durationMs;
  return duration == null ? at : Math.min(at, duration);
}
