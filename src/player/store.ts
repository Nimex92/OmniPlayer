import { create } from 'zustand';
import type { Playback, Track } from '../api/types.ts';
import type { Command, RemoteState } from '../api/devices.ts';
import { createQueue, currentTrack, cycleRepeat, manualNext, next as nextInQueue, prev as prevInQueue, toggleShuffle, type Queue } from './queue.ts';
import { engine } from './audio.ts';
import { playQueueCommand, remoteQueue } from './remote.ts';

export type Quality = 'auto' | 'original' | 'light';
const QUALITY_KEY = 'op.quality';

const readQuality = (): Quality => {
  const v = typeof localStorage !== 'undefined' ? localStorage.getItem(QUALITY_KEY) : null;
  return v === 'original' || v === 'light' ? v : 'auto';
};

const VOLUME_KEY = 'op.volume';
const MUTED_KEY = 'op.muted';
const readVolume = (): number => {
  const v = Number(typeof localStorage !== 'undefined' ? localStorage.getItem(VOLUME_KEY) : NaN);
  return Number.isFinite(v) && v >= 0 && v <= 1 && localStorage.getItem(VOLUME_KEY) !== null ? v : 1;
};
const readMuted = () => typeof localStorage !== 'undefined' && localStorage.getItem(MUTED_KEY) === '1';

/** Por dónde salen las órdenes al que suena (lo pone `devices.ts` al conectar). */
let sendCommand: ((c: Command) => void) | null = null;
export function setCommandSender(fn: ((c: Command) => void) | null): void {
  sendCommand = fn;
}
const command = (c: Command) => sendCommand?.(c);
const NEXT_REPEAT = { off: 'all', all: 'one', one: 'off' } as const;

/**
 * Arrastrar la barra o el volumen haciendo de mando: un deslizador da decenas de pasos por segundo y el servidor corta
 * a partir de 100 mensajes en 10 s. Sale el primero al momento y, mientras se arrastra, como mucho uno cada 250 ms
 * (el último siempre llega).
 */
const DRAG_EVERY_MS = 250;
type DragKind = 'seek' | 'volume';
const drag: Record<DragKind, { timer: ReturnType<typeof setTimeout> | null; pending: Command | null }> = {
  seek: { timer: null, pending: null },
  volume: { timer: null, pending: null },
};
function dragCommand(kind: DragKind, c: Command): void {
  const slot = drag[kind];
  if (slot.timer) {
    slot.pending = c;
    return;
  }
  command(c);
  const tick = () => {
    const next = slot.pending;
    slot.pending = null;
    slot.timer = next ? setTimeout(tick, DRAG_EVERY_MS) : null;
    if (next) command(next);
  };
  slot.timer = setTimeout(tick, DRAG_EVERY_MS);
}
/** Olvida lo que quedaba por mandar de un arrastre (otra orden lo sustituye, o ya no se es mando). */
function dropDrag(kind?: DragKind): void {
  for (const k of kind ? [kind] : (['seek', 'volume'] as const)) {
    const slot = drag[k];
    if (slot.timer) clearTimeout(slot.timer);
    slot.timer = null;
    slot.pending = null;
  }
}

/**
 * Lo que se acaba de poner aquí manda sobre lo que diga el que suena durante un momento: los estados que llegan
 * mientras tanto salieron antes de recibir la orden y harían saltar el deslizador atrás.
 */
const HOLD_MS = 1500;
let heldSeek: { ms: number; at: number } | null = null;
let heldVolume: { value: number; at: number } | null = null;
const holding = (h: { at: number } | null): boolean => h !== null && Date.now() - h.at < HOLD_MS;

/** El dispositivo que suena cuando no es esta pestaña (`otherTab`: otra pestaña de este mismo equipo). */
export interface RemoteDevice {
  deviceId: string;
  name: string;
  otherTab: boolean;
}

/** «Reproduciendo desde la lista X», con enlace a ella. */
export interface PlaySource {
  label: string;
  name: string;
  to: string;
}

export interface PlayerState {
  queue: Queue | null;
  current: Track | null;
  isPlaying: boolean;
  positionMs: number;
  durationMs: number;
  quality: Quality;
  /** Volumen de 0 a 1 (en iPhone lo manda el botón del teléfono y esto no hace nada). */
  volume: number;
  muted: boolean;
  expanded: boolean;
  notice: string | null;
  playList: (tracks: Track[], startIndex?: number, opts?: { shuffle?: boolean; source?: PlaySource }) => void;
  /** Desde dónde se lanzó la cola (una lista, «Tus me gusta»); sin él, la vista ampliada dice el álbum. */
  source: PlaySource | null;
  toggle: () => void;
  next: () => void;
  prev: () => void;
  seek: (ms: number) => void;
  setQuality: (q: Quality) => void;
  setVolume: (v: number) => void;
  toggleMute: () => void;
  toggleShuffle: () => void;
  cycleRepeat: () => void;
  setExpanded: (v: boolean) => void;
  /** Uso interno del motor de audio. */
  patch: (patch: Partial<PlayerState>) => void;
  /** Al acabar una canción: la siguiente, o parar al final de la cola. */
  onEnded: () => void;
  /** Pone lo que sonaba en otro dispositivo (o antes de recargar), en pausa y en su segundo. */
  restore: (pb: Playback) => void;
  /** Vacía el reproductor (al cambiar de cuenta). */
  clear: () => void;
  /**
   * Suena en otro dispositivo (o en otra pestaña): mientras está puesto, el reproductor es un espejo de ese y los
   * controles mandan órdenes en vez de tocar el audio de aquí.
   */
  remote: RemoteDevice | null;
  /** Pasa a mando: para y descarga el audio de aquí. */
  enterRemote: (r: RemoteDevice) => void;
  /** Espeja el estado del que suena (sin guardar nada en `localStorage`). */
  applyRemote: (s: RemoteState) => void;
  /** Deja de ser mando: quita el espejo y vuelve al volumen guardado. */
  leaveRemote: () => void;
}

export const usePlayer = create<PlayerState>((set, get) => {
  /** Pone una cola y carga su canción actual. */
  const go = (queue: Queue | null, autoplay = true) => {
    const track = queue ? currentTrack(queue) : null;
    set({ queue, current: track, positionMs: 0, durationMs: track?.durationMs ?? 0 });
    if (track) engine.load(track, get().quality, autoplay);
    else engine.stop();
  };

  /** Último volumen distinto de 0 del que suena (para quitarle el silencio desde aquí). */
  let lastRemoteVolume = 1;
  const remote = () => get().remote;

  return {
    queue: null,
    current: null,
    isPlaying: false,
    positionMs: 0,
    durationMs: 0,
    quality: readQuality(),
    volume: readVolume(),
    muted: readMuted(),
    expanded: false,
    notice: null,
    source: null,
    remote: null,

    playList: (tracks, startIndex = 0, opts = {}) => {
      if (!tracks.length) return;
      if (remote()) return command(playQueueCommand(tracks, startIndex, !!opts.shuffle));
      set({ source: opts.source ?? null });
      go(createQueue(tracks, startIndex, { shuffle: opts.shuffle }));
    },
    toggle: () => {
      if (remote()) return command({ kind: get().isPlaying ? 'pause' : 'play' });
      if (get().isPlaying) engine.pause();
      else engine.play();
    },
    next: () => {
      if (remote()) return command({ kind: 'next' });
      const q = get().queue;
      if (!q) return;
      engine.finishPlay(false);
      go(manualNext(q));
    },
    prev: () => {
      if (remote()) return command({ kind: 'prev' });
      const q = get().queue;
      if (!q) return;
      const p = prevInQueue(q, engine.positionMs());
      if (p.index === q.index) return engine.seek(0);
      engine.finishPlay(false);
      go(p);
    },
    seek: (ms) => {
      if (!remote()) return engine.seek(ms);
      const positionMs = Math.max(0, Math.round(ms));
      heldSeek = { ms: positionMs, at: Date.now() };
      set({ positionMs });
      dragCommand('seek', { kind: 'seek', positionMs });
    },
    setQuality: (quality) => {
      localStorage.setItem(QUALITY_KEY, quality);
      set({ quality }); // se aplica desde la siguiente canción, sin cortar la actual
    },
    setVolume: (v) => {
      const volume = Math.min(1, Math.max(0, v));
      if (remote()) {
        heldVolume = { value: volume, at: Date.now() };
        set({ volume, muted: volume === 0 });
        return dragCommand('volume', { kind: 'volume', value: volume });
      }
      localStorage.setItem(VOLUME_KEY, String(volume));
      // Subir el volumen quita el silencio, como en cualquier reproductor.
      const muted = volume > 0 ? false : get().muted;
      localStorage.setItem(MUTED_KEY, muted ? '1' : '0');
      set({ volume, muted });
      engine.setVolume(volume, muted);
    },
    toggleMute: () => {
      if (remote()) {
        dropDrag('volume');
        heldVolume = null;
        return command({ kind: 'volume', value: get().volume > 0 ? 0 : lastRemoteVolume });
      }
      const muted = !get().muted;
      localStorage.setItem(MUTED_KEY, muted ? '1' : '0');
      set({ muted });
      engine.setVolume(get().volume, muted);
    },
    toggleShuffle: () => {
      if (remote()) return command({ kind: 'shuffle', on: !get().queue?.shuffle });
      const q = get().queue;
      if (q) set({ queue: toggleShuffle(q) });
    },
    cycleRepeat: () => {
      if (remote()) return command({ kind: 'repeat', mode: NEXT_REPEAT[get().queue?.repeat ?? 'off'] });
      const q = get().queue;
      if (q) set({ queue: cycleRepeat(q) });
    },
    setExpanded: (expanded) => set({ expanded }),
    patch: (patch) => set(patch),
    restore: (pb) => {
      const queue: Queue = { tracks: pb.tracks, order: pb.order, index: pb.index, repeat: pb.repeat, shuffle: pb.shuffle };
      const track = currentTrack(queue);
      if (!track) return;
      if (get().isPlaying) engine.pause();
      set({ source: null, queue, current: track, positionMs: pb.positionMs, durationMs: track.durationMs ?? 0, isPlaying: false });
      engine.load(track, get().quality, false, pb.positionMs);
    },
    clear: () => {
      engine.stop();
      set({ source: null, queue: null, current: null, isPlaying: false, positionMs: 0, durationMs: 0, expanded: false });
    },
    enterRemote: (r) => {
      if (remote()) return set({ remote: r });
      // Lo de aquí deja de verse: hasta que llegue el estado del que suena, el reproductor queda vacío.
      set({ remote: r, source: null, queue: null, current: null, isPlaying: false, positionMs: 0, durationMs: 0 });
      engine.stop();
    },
    applyRemote: (s) => {
      if (!remote()) return;
      if (s.volume > 0) lastRemoteVolume = s.volume;
      const now = Date.now();
      // Un salto hecho aquí solo vale para la misma canción.
      const positionMs = heldSeek && holding(heldSeek) && s.track?.id === get().current?.id ? heldSeek.ms + (s.playing ? now - heldSeek.at : 0) : s.positionMs;
      const volume = heldVolume && holding(heldVolume) ? heldVolume.value : s.volume;
      set({ queue: remoteQueue(s), current: s.track, isPlaying: s.playing, positionMs, durationMs: s.track?.durationMs ?? 0, volume, muted: volume === 0 });
    },
    leaveRemote: () => {
      if (!remote()) return;
      dropDrag();
      heldSeek = heldVolume = null;
      const volume = readVolume();
      const muted = readMuted();
      set({ remote: null, source: null, queue: null, current: null, isPlaying: false, positionMs: 0, durationMs: 0, volume, muted });
      engine.setVolume(volume, muted);
    },
    onEnded: () => {
      const q = get().queue;
      const n = q ? nextInQueue(q) : null;
      if (n) go(n);
      else set({ isPlaying: false, positionMs: 0 });
    },
  };
});
