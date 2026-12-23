import type { Playback, Repeat } from '../api/types.ts';
import type { Queue } from './queue.ts';

/** Lo que se manda a PUT /me/playback. */
export interface PlaybackSnapshot {
  trackIds: string[];
  order: number[];
  index: number;
  positionMs: number;
  shuffle: boolean;
  repeat: Repeat;
  device: string;
}

const MAX = 1000;

/**
 * Foto de la cola para guardarla. Si pasa de 1000 canciones, se guarda una ventana de 1000 en el orden de
 * reproducción alrededor de la que suena (200 antes como mucho), conservando el orden original entre ellas.
 */
export function snapshot(q: Queue | null, positionMs: number, device: string): PlaybackSnapshot | null {
  if (!q || !q.tracks.length) return null;
  let { order, index } = q;
  let tracks = q.tracks;
  if (tracks.length > MAX) {
    const start = Math.min(Math.max(0, index - 200), order.length - MAX);
    const slice = order.slice(start, start + MAX);
    const kept = slice.toSorted((a, b) => a - b);
    const at = new Map(kept.map((orig, i) => [orig, i]));
    tracks = kept.map((i) => q.tracks[i]!);
    order = slice.map((i) => at.get(i)!);
    index -= start;
  }
  return { trackIds: tracks.map((t) => t.id), order, index, positionMs: Math.max(0, Math.floor(positionMs)), shuffle: q.shuffle, repeat: q.repeat, device };
}

/** ¿Lo guardado en el servidor es otra cosa que lo que hay aquí? (otra canción, o más de 3 s de diferencia) */
export function isDifferent(local: Queue | null, localPositionMs: number, remote: Playback): boolean {
  if (!local) return true;
  const localId = local.tracks[local.order[local.index] ?? -1]?.id;
  const remoteId = remote.tracks[remote.order[remote.index] ?? -1]?.id;
  return localId !== remoteId || Math.abs(localPositionMs - remote.positionMs) > 3000;
}

/** «Firefox en Linux», «Safari en iPhone»… para saber desde dónde se escuchaba. */
export function deviceLabel(ua: string): string {
  const browser = /Edg\//.test(ua) ? 'Edge' : /Firefox\//.test(ua) ? 'Firefox' : /Chrome\//.test(ua) ? 'Chrome' : /Safari\//.test(ua) ? 'Safari' : 'Navegador';
  const os = /iPhone/.test(ua)
    ? 'iPhone'
    : /iPad/.test(ua)
      ? 'iPad'
      : /Android/.test(ua)
        ? 'Android'
        : /Windows/.test(ua)
          ? 'Windows'
          : /Mac OS X/.test(ua)
            ? 'Mac'
            : /Linux/.test(ua)
              ? 'Linux'
              : 'otro sistema';
  return `${browser} en ${os}`;
}
