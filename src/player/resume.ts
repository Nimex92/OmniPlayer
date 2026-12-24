import { useEffect } from 'react';
import { api } from '../api/client.ts';
import type { Playback } from '../api/types.ts';
import { useSession } from '../auth/useSession.ts';
import { usePlayer, type PlayerState } from './store.ts';
import { deviceLabel, isDifferent, snapshot } from './snapshot.ts';

const EVERY_MS = 15_000;
let restoring = false;
let lastUserId: string | null = null;
/** Hay algo hecho aquí que el servidor aún no tiene (y que, por tanto, no debe pisar lo de otro dispositivo). */
let dirty = false;

const current = (s: PlayerState) => snapshot(s.queue, s.positionMs, deviceLabel(navigator.userAgent));

/**
 * Guarda lo que suena. Al cerrar la página va con `keepalive`, para que llegue aunque la pestaña ya no exista.
 * Solo si aquí suena algo o hay un cambio sin guardar: una pestaña en pausa que nadie ha tocado no debe pisar lo que
 * se ha escuchado después en otro dispositivo.
 */
async function save(keepalive = false) {
  const s = usePlayer.getState();
  // Haciendo de mando, lo que se ve es lo del que suena: guardarlo es cosa suya.
  if (s.remote || (!s.isPlaying && !dirty)) return;
  const body = current(s);
  if (!body) return;
  dirty = false;
  try {
    await fetch('/api/v1/me/playback', { method: 'PUT', credentials: 'include', keepalive, headers: { 'content-type': 'application/json' }, body: JSON.stringify(body) });
  } catch {
    // Sin conexión: ya se guardará la próxima vez.
    dirty = true;
  }
}

/** Trae lo guardado y lo pone en pausa si es distinto de lo de aquí y aquí no está sonando nada. */
async function load() {
  if (usePlayer.getState().isPlaying || usePlayer.getState().remote) return;
  let playback: Playback | null;
  try {
    ({ playback } = await api<{ playback: Playback | null }>('/me/playback'));
  } catch {
    return;
  }
  const s = usePlayer.getState();
  if (!playback || s.isPlaying || s.remote || dirty || !isDifferent(s.queue, s.positionMs, playback)) return;
  restoring = true;
  try {
    s.restore(playback);
  } finally {
    restoring = false;
  }
}

/** Vuelve a mirar lo guardado (al perder la conexión con el que sonaba). */
export const reloadPlayback = (): Promise<void> => load();

/**
 * Pone lo que llega de otro dispositivo (`ended`, `takeover`) sin marcarlo como cambio de aquí: así no se guarda en
 * `/me/playback` y no pisa lo que el que sonaba suba después (un móvil que siguió sin red, por ejemplo).
 */
export function restoreQuietly(pb: Playback): void {
  restoring = true;
  try {
    usePlayer.getState().restore(pb);
    dirty = false;
  } finally {
    restoring = false;
  }
}

/**
 * «Seguir por donde iba»: al entrar (y al volver a la pestaña con nada sonando) recupera lo último que sonaba en
 * cualquier dispositivo; mientras suena, lo guarda al cambiar de canción, al pausar, cada 15 s y al cerrar.
 */
export function useResume() {
  const { user } = useSession();
  useEffect(() => {
    if (!user) return;
    // Otra cuenta en el mismo navegador: no se queda con la cola de la anterior.
    if (lastUserId && lastUserId !== user.id) {
      usePlayer.getState().clear();
      dirty = false;
    }
    lastUserId = user.id;
    void load();

    let pending: ReturnType<typeof setTimeout> | undefined;
    const soon = () => {
      clearTimeout(pending);
      pending = setTimeout(() => void save(), 800);
    };
    const unsubscribe = usePlayer.subscribe((s, prev) => {
      // Entrar o salir del modo mando tampoco es un cambio de aquí.
      if (restoring || s.remote || prev.remote) return;
      const changed = s.current?.id !== prev.current?.id || s.isPlaying !== prev.isPlaying || s.queue?.shuffle !== prev.queue?.shuffle || s.queue?.repeat !== prev.queue?.repeat;
      // En pausa, mover la barra también cuenta (sonando, la posición cambia sola y ya se guarda cada 15 s).
      const seeked = !s.isPlaying && Math.abs(s.positionMs - prev.positionMs) > 1500;
      if (changed || seeked) {
        dirty = true;
        soon();
      }
    });
    const tick = setInterval(() => usePlayer.getState().isPlaying && void save(), EVERY_MS);
    const onVisible = () => (document.visibilityState === 'visible' ? void load() : void save(true));
    const onHide = () => void save(true);
    // Volver a la ventana sin que la pestaña llegara a ocultarse (otra ventana encima) también mira si hay algo nuevo.
    const onFocus = () => void load();
    document.addEventListener('visibilitychange', onVisible);
    window.addEventListener('pagehide', onHide);
    window.addEventListener('focus', onFocus);
    return () => {
      unsubscribe();
      clearTimeout(pending);
      clearInterval(tick);
      document.removeEventListener('visibilitychange', onVisible);
      window.removeEventListener('pagehide', onHide);
      window.removeEventListener('focus', onFocus);
    };
  }, [user]);
}
