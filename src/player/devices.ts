import { useEffect } from 'react';
import { create, type StoreApi, type UseBoundStore } from 'zustand';
import { api } from '../api/client.ts';
import type { Playback } from '../api/types.ts';
import { PROGRESS_EVERY_MS, type ClientMessage, type DeliveredCommand, type DeviceInfo, type RemoteState, type ServerMessage } from '../api/devices.ts';
import { useSession } from '../auth/useSession.ts';
import { engine } from './audio.ts';
import { DeviceLink, socketUrl, type LinkStatus } from './deviceLink.ts';
import { connId, deviceId, deviceInfo, deviceStateOf, positionNow, saveDeviceName } from './remote.ts';
import { reloadPlayback, restoreQuietly } from './resume.ts';
import { setCommandSender, usePlayer, type PlayerState } from './store.ts';

export interface DevicesView {
  status: LinkStatus;
  /** Id de este equipo (lo comparten todas sus pestañas). */
  selfId: string;
  devices: DeviceInfo[];
  activeId: string | null;
  /** Esta pestaña es la que suena en el activo. */
  here: boolean;
  /** Pasa la música a ese dispositivo. */
  transfer(deviceId: string): void;
  /** Cambia el nombre de este equipo; false si no vale (vacío o más de 60 caracteres). */
  rename(name: string): boolean;
}

/** Por dónde se manda al servidor (la conexión abierta, o nada). */
let send: (m: ClientMessage) => boolean = () => false;

export const useDevices: UseBoundStore<StoreApi<DevicesView>> = create<DevicesView>(() => ({
  status: 'off',
  selfId: deviceId(),
  devices: [],
  activeId: null,
  here: false,
  transfer: (to) => void send({ type: 'transfer', to }),
  rename: (raw) => {
    const name = saveDeviceName(raw);
    if (!name) return false;
    send({ type: 'rename', name });
    return true;
  },
}));

const player = () => usePlayer.getState();
const activeHere = () => {
  const d = useDevices.getState();
  return d.activeId === d.selfId && d.here;
};

// ── Espejo del que suena ─────────────────────────────────────────────

const TICK_MS = 500;
let mirror: { state: RemoteState; at: number } | null = null;
let ticker: ReturnType<typeof setInterval> | null = null;

/** Mientras suena en otro, la barra avanza sola entre un estado y el siguiente. */
function mirrorState(state: RemoteState): void {
  player().applyRemote(state);
  mirror = { state, at: Date.now() };
  ticker ??= setInterval(() => {
    const p = player();
    if (!mirror || !p.remote) return;
    // Avanza desde lo que se ve: un salto hecho aquí que el que suena aún no ha confirmado no vuelve atrás.
    const now = Date.now();
    p.patch({ positionMs: positionNow({ ...mirror.state, positionMs: p.positionMs, playing: p.isPlaying }, mirror.at, now) });
    mirror.at = now;
  }, TICK_MS);
}

function leaveMirror(): void {
  if (ticker) clearInterval(ticker);
  ticker = null;
  mirror = null;
  player().leaveRemote();
}

// ── Publicar lo que suena aquí ───────────────────────────────────────

const PUBLISH_DELAY_MS = 300;
const SEEK_MS = 1500;
let publishTimer: ReturnType<typeof setTimeout> | null = null;
let progressTimer: ReturnType<typeof setInterval> | null = null;
let watching = false;

function publishNow(): void {
  if (publishTimer) clearTimeout(publishTimer);
  publishTimer = null;
  const s = player();
  if (s.remote) return;
  const state = deviceStateOf(s.queue, s.positionMs, s.isPlaying, s.muted ? 0 : s.volume);
  if (state) send({ type: 'state', state });
}

/** `progress` cada 5 s, solo mientras suena aquí y esta es la conexión activa. */
function syncProgress(): void {
  const s = player();
  const want = !s.remote && s.isPlaying && activeHere();
  if (want && !progressTimer) {
    progressTimer = setInterval(() => {
      const p = player();
      if (!p.remote && p.isPlaying && activeHere()) send({ type: 'progress', positionMs: Math.max(0, Math.floor(p.positionMs)), playing: true });
      else syncProgress();
    }, PROGRESS_EVERY_MS);
  } else if (!want && progressTimer) {
    clearInterval(progressTimer);
    progressTimer = null;
  }
}

function onPlayerChange(s: PlayerState, prev: PlayerState): void {
  syncProgress();
  // Entrar o salir del modo mando no es un cambio de aquí (el espejo lo pinta el que suena).
  if (s.remote || prev.remote) return;
  // Cola, canción y sonar/pausa se publican al momento: un traspaso (o un `ended`) que llegue justo después tiene que
  // partir de esto, no de lo anterior. Volumen y posición, que cambian a ráfagas, esperan un poco.
  const discrete = s.queue !== prev.queue || s.current?.id !== prev.current?.id || s.isPlaying !== prev.isPlaying;
  const gradual = s.volume !== prev.volume || s.muted !== prev.muted || Math.abs(s.positionMs - prev.positionMs) > SEEK_MS;
  if (!(discrete || gradual) || !(activeHere() || s.isPlaying)) return;
  if (discrete) return publishNow();
  if (publishTimer) clearTimeout(publishTimer);
  publishTimer = setTimeout(() => {
    publishTimer = null;
    const now = player();
    if (activeHere() || now.isPlaying) publishNow();
  }, PUBLISH_DELAY_MS);
}

/** Una sola vez por página: escucha los cambios del reproductor para publicarlos. */
function watchPlayer(): void {
  if (watching) return;
  watching = true;
  usePlayer.subscribe(onPlayerChange);
}

// ── Volver a ser el activo sin traspaso ──────────────────────────────

/** Lo que tarda como mucho el `takeover` de un traspaso detrás de su `devices`. */
const REGAIN_GRACE_MS = 1000;
/** Lo que sonaba aquí justo antes de pasar a mando. */
let beforeRemote: Playback | null = null;
let regainTimer: ReturnType<typeof setTimeout> | null = null;

function forgetBeforeRemote(): void {
  if (regainTimer) clearTimeout(regainTimer);
  regainTimer = null;
  beforeRemote = null;
}

function playbackOf(s: PlayerState): Playback | null {
  const q = s.queue;
  if (!q?.tracks.length) return null;
  return { tracks: q.tracks, order: q.order, index: q.index, positionMs: s.positionMs, shuffle: q.shuffle, repeat: q.repeat, device: null, updatedAt: Date.now() };
}

/**
 * Esta pestaña vuelve a ser la activa sin `takeover`: un «sonando» suyo llegó al servidor detrás del de otro, que ya
 * se ha callado. Aquí ya no suena nada (al pasar a mando se vació), así que pone lo que tenía en pausa y lo publica en
 * pausa: los mandos no deben enseñar un «sonando» que no suena.
 */
function regainWithoutTakeover(): void {
  regainTimer = null;
  const pb = beforeRemote;
  beforeRemote = null;
  if (!activeHere() || player().remote) return;
  // Al cambiar la cola, `onPlayerChange` la publica (es la activa).
  if (player().queue) publishNow();
  else if (pb) restoreQuietly(pb);
  else void reloadPlayback();
}

// ── Mensajes del servidor ────────────────────────────────────────────

/** Ejecuta aquí una orden de un mando (solo llega a la conexión activa). */
function run(c: DeliveredCommand): void {
  const p = player();
  switch (c.kind) {
    case 'play':
      return engine.play();
    case 'pause':
      return engine.pause();
    case 'next':
      return p.next();
    case 'prev':
      return p.prev();
    case 'seek':
      return p.seek(c.positionMs);
    case 'playQueue':
      return p.playList(c.tracks, c.index, { shuffle: c.shuffle });
    case 'shuffle':
      if (!!p.queue?.shuffle !== c.on) p.toggleShuffle();
      return;
    case 'repeat':
      if (p.queue) p.patch({ queue: { ...p.queue, repeat: c.mode } });
      return;
    case 'volume':
      return p.setVolume(c.value);
  }
}

/** Lo que hace la web con cada mensaje del canal de dispositivos. */
export function handleServerMessage(msg: ServerMessage, sendFn: (m: ClientMessage) => boolean): void {
  send = sendFn;
  watchPlayer();
  switch (msg.type) {
    case 'devices': {
      const { selfId } = useDevices.getState();
      useDevices.setState({ devices: msg.devices, activeId: msg.activeId, here: msg.here });
      const activeId = msg.activeId;
      const here = activeId === selfId && msg.here;
      if (activeId && !here) {
        // Mando: suena otro equipo, u otra pestaña de este. Si aquí sonaba algo, se calla (enterRemote para el audio).
        // Lo pendiente de publicar no sale: el servidor ya tiene a otro, y un «sonando» de aquí volvería a reclamar.
        if (publishTimer) clearTimeout(publishTimer);
        publishTimer = null;
        if (!player().remote) beforeRemote = playbackOf(player());
        const name = msg.devices.find((d) => d.id === activeId)?.name ?? '';
        player().enterRemote({ deviceId: activeId, name, otherTab: activeId === selfId });
      } else if (player().remote) {
        leaveMirror();
        if (here) {
          if (regainTimer) clearTimeout(regainTimer);
          regainTimer = setTimeout(regainWithoutTakeover, REGAIN_GRACE_MS);
        } else beforeRemote = null;
      } else if (!activeId && player().isPlaying) {
        // Al reconectar (o si el servidor se ha reiniciado) nadie es el activo: esta pestaña suena, así que lo dice ya
        // y vuelve a serlo. Solo lo reclama la que suena de verdad; si fueran dos, gana la última y la otra se calla.
        publishNow();
      }
      syncProgress();
      return;
    }
    case 'state':
      if (player().remote) mirrorState(msg.state);
      return;
    case 'command':
      if (!player().remote) run(msg.command);
      return;
    case 'takeover':
      forgetBeforeRemote();
      leaveMirror();
      if (msg.playback) restoreQuietly(msg.playback);
      if (msg.play) engine.play();
      publishNow();
      return;
    case 'ended':
      forgetBeforeRemote();
      leaveMirror();
      if (msg.playback) restoreQuietly(msg.playback);
      return;
    case 'ping':
    case 'error':
      return;
  }
}

/** Se ha cortado la conexión: sin canal no hay mando, y se mira lo guardado. */
function onDisconnected(): void {
  forgetBeforeRemote();
  useDevices.setState({ devices: [], activeId: null, here: false });
  syncProgress();
  if (!player().remote) return;
  leaveMirror();
  void reloadPlayback();
}

/** En `Layout`: abre el canal al tener sesión y lo cierra al salir o al cambiar de cuenta. */
export function useDeviceLink(): void {
  const { user } = useSession();
  const userId = user?.id;
  useEffect(() => {
    if (!userId) return;
    let wasOpen = false;
    const link = new DeviceLink({
      url: socketUrl(location),
      conn: connId(),
      device: () => deviceInfo(navigator.userAgent, deviceId()),
      onMessage: (msg) => handleServerMessage(msg, (m) => link.send(m)),
      onStatus: (status) => {
        useDevices.setState({ status });
        if (status === 'open') wasOpen = true;
        else if (wasOpen) {
          wasOpen = false;
          onDisconnected();
        }
      },
      // La sesión ha caducado o se ha cerrado: la app ya manda a «Entrar» si es eso.
      onUnauthorized: () => void api('/auth/me').catch(() => {}),
    });
    send = (m) => link.send(m);
    setCommandSender((command) => void link.send({ type: 'command', command }));
    watchPlayer();
    link.start();
    return () => {
      // Al salir o cambiar de cuenta no se vuelve a mirar lo guardado: ya lo hace `useResume` con la cuenta nueva.
      wasOpen = false;
      setCommandSender(null);
      send = () => false;
      forgetBeforeRemote();
      link.stop();
      useDevices.setState({ status: 'off', devices: [], activeId: null, here: false });
      if (player().remote) leaveMirror();
    };
  }, [userId]);
}
