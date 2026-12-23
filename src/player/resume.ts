import { useEffect } from 'react';
import { api } from '../api/client.ts';
import type { Playback } from '../api/types.ts';
import { useSession } from '../auth/useSession.ts';
import { usePlayer, type PlayerState } from './store.ts';
import { deviceLabel, isDifferent, snapshot } from './snapshot.ts';

const EVERY_MS = 15_000;
let restoring = false;
let lastUserId: string | null = null;

const current = (s: PlayerState) => snapshot(s.queue, s.positionMs, deviceLabel(navigator.userAgent));

/** Guarda lo que suena. Al cerrar la página va con `keepalive`, para que llegue aunque la pestaña ya no exista. */
async function save(keepalive = false) {
  const body = current(usePlayer.getState());
  if (!body) return;
  try {
    await fetch('/api/v1/me/playback', { method: 'PUT', credentials: 'include', keepalive, headers: { 'content-type': 'application/json' }, body: JSON.stringify(body) });
  } catch {
    // Sin conexión: ya se guardará la próxima vez.
  }
}

/** Trae lo guardado y lo pone en pausa si es distinto de lo de aquí y aquí no está sonando nada. */
async function load() {
  if (usePlayer.getState().isPlaying) return;
  let playback: Playback | null;
  try {
    ({ playback } = await api<{ playback: Playback | null }>('/me/playback'));
  } catch {
    return;
  }
  const s = usePlayer.getState();
  if (!playback || s.isPlaying || !isDifferent(s.queue, s.positionMs, playback)) return;
  restoring = true;
  try {
    s.restore(playback);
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
    if (lastUserId && lastUserId !== user.id) usePlayer.getState().clear();
    lastUserId = user.id;
    void load();

    let pending: ReturnType<typeof setTimeout> | undefined;
    const soon = () => {
      clearTimeout(pending);
      pending = setTimeout(() => void save(), 800);
    };
    const unsubscribe = usePlayer.subscribe((s, prev) => {
      if (restoring) return;
      if (s.current?.id !== prev.current?.id || s.isPlaying !== prev.isPlaying || s.queue?.shuffle !== prev.queue?.shuffle || s.queue?.repeat !== prev.queue?.repeat) soon();
    });
    const tick = setInterval(() => usePlayer.getState().isPlaying && void save(), EVERY_MS);
    const onVisible = () => (document.visibilityState === 'visible' ? void load() : void save(true));
    const onHide = () => void save(true);
    document.addEventListener('visibilitychange', onVisible);
    window.addEventListener('pagehide', onHide);
    return () => {
      unsubscribe();
      clearTimeout(pending);
      clearInterval(tick);
      document.removeEventListener('visibilitychange', onVisible);
      window.removeEventListener('pagehide', onHide);
    };
  }, [user]);
}
