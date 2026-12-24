import type { Track } from '../api/types.ts';
import { api, coverUrl } from '../api/client.ts';
import { usePlayer, type Quality } from './store.ts';
import { currentTrack, next as nextInQueue } from './queue.ts';

/**
 * Motor de audio: un único <audio> para toda la vida de la página (así sigue sonando con el móvil bloqueado)
 * y la Media Session (título, carátula y controles en la pantalla de bloqueo).
 */

let el: HTMLAudioElement | null = null;
let track: Track | null = null;
let retried = false;
interface PlayRecord {
  id: number | null;
  pending: Promise<number | null> | null;
  ms: number;
  last: number;
  finished: boolean;
}
let play: PlayRecord | null = null;
let lastPositionUpdate = 0;

const state = () => usePlayer.getState();

export const streamUrl = (id: string, quality: Quality) => `/api/v1/tracks/${id}/stream?quality=${quality}`;

function audio(): HTMLAudioElement {
  if (el) return el;
  el = document.createElement('audio');
  el.id = 'omniplayer-audio';
  el.preload = 'auto';
  el.setAttribute('playsinline', '');
  document.body.append(el);
  el.volume = state().volume;
  el.muted = state().muted;

  // Mientras suena en otro dispositivo, el reproductor es un espejo de aquel: lo que pase en este <audio> no cuenta.
  const listen = (type: keyof HTMLMediaElementEventMap, fn: () => void) =>
    el!.addEventListener(type, () => {
      if (!state().remote) fn();
    });
  listen('playing', () => {
    state().patch({ isPlaying: true });
    startPlay();
    prefetchNext();
  });
  listen('pause', () => state().patch({ isPlaying: false }));
  listen('loadedmetadata', () => {
    if (Number.isFinite(el!.duration)) state().patch({ durationMs: el!.duration * 1000 });
  });
  listen('timeupdate', onTime);
  // En iOS solo se puede seguir sin gesto del usuario si la siguiente se asigna aquí mismo.
  listen('ended', () => {
    finishPlay(true);
    state().onEnded();
  });
  listen('error', () => void onError());
  window.addEventListener('pagehide', () => finishPlay(false));
  setupMediaSession();
  return el;
}

function onTime() {
  const a = el!;
  const now = a.currentTime;
  if (play) {
    const d = now - play.last;
    if (d > 0 && d < 2) play.ms += d * 1000;
    play.last = now;
  }
  state().patch({ positionMs: now * 1000 });
  if ('mediaSession' in navigator && Date.now() - lastPositionUpdate > 1000 && Number.isFinite(a.duration)) {
    lastPositionUpdate = Date.now();
    try {
      navigator.mediaSession.setPositionState({ duration: a.duration, position: Math.min(now, a.duration), playbackRate: a.playbackRate });
    } catch {
      /* algunos navegadores lo rechazan mientras carga */
    }
  }
}

async function onError() {
  if (!track) return;
  if (!retried) {
    retried = true;
    const at = el!.currentTime;
    el!.src = streamUrl(track.id, state().quality);
    el!.currentTime = at;
    void el!.play().catch(() => {});
    return;
  }
  // ¿Ha caducado la sesión? La API avisa a la app (y manda a «Entrar») si es eso.
  try {
    await api('/auth/me');
  } catch {
    return;
  }
  state().patch({ notice: 'No se ha podido reproducir esta canción.' });
  state().next();
}

let prefetched = '';

/**
 * Pide los dos primeros bytes de la siguiente canción: si hace falta la versión ligera, el servidor la prepara
 * ya, y al pasar de canción no hay que esperar a la conversión.
 */
function prefetchNext() {
  const { queue, quality } = state();
  if (!queue) return;
  const n = nextInQueue(queue);
  const t = n ? currentTrack(n) : null;
  if (!t || t.id === track?.id) return;
  const url = streamUrl(t.id, quality);
  if (url === prefetched) return;
  prefetched = url;
  void fetch(url, { credentials: 'include', headers: { range: 'bytes=0-1' } }).then((r) => r.body?.cancel()).catch(() => {});
}

function startPlay() {
  if (!track || play) return;
  const startedAt = Date.now();
  const p: PlayRecord = { id: null, pending: null, ms: 0, last: el!.currentTime, finished: false };
  p.pending = api<{ id: number }>('/plays', { method: 'POST', json: { trackId: track.id, startedAt, client: 'web' } })
    .then((r) => (p.id = r.id))
    .catch(() => null);
  play = p;
}

/** Cierra la escucha en curso (al acabar, saltar o cerrar la página). */
function finishPlay(completed: boolean) {
  const p = play;
  play = null;
  if (!p || p.finished) return;
  p.finished = true;
  const send = (id: number | null) => {
    if (id == null) return;
    void fetch(`/api/v1/plays/${id}`, {
      method: 'PATCH',
      credentials: 'include',
      keepalive: true,
      headers: { 'content-type': 'application/json' },
      body: JSON.stringify({ msPlayed: Math.round(p.ms), completed }),
    }).catch(() => {});
  };
  if (p.id != null) send(p.id);
  else void p.pending?.then(send);
}

function setupMediaSession() {
  if (!('mediaSession' in navigator)) return;
  const ms = navigator.mediaSession;
  const on = (action: MediaSessionAction, handler: MediaSessionActionHandler) => {
    try {
      ms.setActionHandler(action, handler);
    } catch {
      /* acción no soportada */
    }
  };
  on('play', () => engine.play());
  on('pause', () => engine.pause());
  on('previoustrack', () => state().prev());
  on('nexttrack', () => state().next());
  on('seekto', (d) => d.seekTime != null && engine.seek(d.seekTime * 1000));
}

function updateMetadata(t: Track) {
  if (!('mediaSession' in navigator) || typeof MediaMetadata === 'undefined') return;
  const artwork = t.hasCover
    ? [
        { src: new URL(coverUrl(t.id, 200), location.href).href, sizes: '200x200', type: 'image/jpeg' },
        { src: new URL(coverUrl(t.id, 600), location.href).href, sizes: '600x600', type: 'image/jpeg' },
      ]
    : [
        { src: new URL('/icon-192.png', location.href).href, sizes: '192x192', type: 'image/png' },
        { src: new URL('/icon-512.png', location.href).href, sizes: '512x512', type: 'image/png' },
      ];
  navigator.mediaSession.metadata = new MediaMetadata({ title: t.title, artist: t.artist, album: t.album, artwork });
}

export const engine = {
  /** Carga una canción; `startMs` la deja en ese segundo (para seguir por donde iba). */
  load(t: Track, quality: Quality, autoplay: boolean, startMs = 0) {
    const a = audio();
    finishPlay(false);
    track = t;
    retried = false;
    a.src = streamUrl(t.id, quality);
    if (startMs > 0) {
      // El salto solo se puede hacer cuando el navegador conoce la duración (en iOS, al darle a ▶).
      a.addEventListener('loadedmetadata', () => (a.currentTime = startMs / 1000), { once: true });
    }
    updateMetadata(t);
    if (autoplay) void a.play().catch(() => state().patch({ isPlaying: false }));
  },
  play() {
    void audio().play().catch(() => {});
  },
  pause() {
    audio().pause();
  },
  setVolume(volume: number, muted: boolean) {
    const a = audio();
    a.volume = volume;
    a.muted = muted;
  },
  stop() {
    const a = audio();
    finishPlay(false);
    a.pause();
    a.removeAttribute('src');
    track = null;
  },
  seek(ms: number) {
    const a = audio();
    a.currentTime = Math.max(0, ms / 1000);
    if (play) play.last = a.currentTime;
    state().patch({ positionMs: ms });
  },
  positionMs: () => (el ? el.currentTime * 1000 : 0),
  finishPlay,
};
