import { useQuery, useQueryClient, type QueryClient } from '@tanstack/react-query';
import { create } from 'zustand';
import { api } from '../api/client.ts';
import type { DownloadJob, ExternalTrack, Track } from '../api/types.ts';
import { useSession } from '../auth/useSession.ts';
import { usePlayer } from '../player/store.ts';
import { stopPreview, togglePreview } from '../player/preview.ts';
import { toast } from '../ui/Toast.tsx';

/**
 * Fase 4: al darle al ▶ a una canción de fuera, el servidor la busca en YouTube y la descarga (solo administradores);
 * al terminar suena y ya queda en la biblioteca. Para el resto, el ▶ es el fragmento de 30 s.
 */

const final = (j: DownloadJob) => j.status === 'done' || j.status === 'failed';
const clipPending = (j: DownloadJob) => j.videoStatus === 'pending' || j.videoStatus === 'searching';
const sleep = (ms: number) => new Promise((r) => setTimeout(r, ms));

/** Descargas en curso en esta pestaña, por id de Deezer. */
export const useDownloads = create<{ jobs: Record<number, DownloadJob>; latest: number | null }>(() => ({ jobs: {}, latest: null }));
const setJob = (deezerId: number, job: DownloadJob | null) =>
  useDownloads.setState((s) => {
    const jobs = { ...s.jobs };
    if (job) jobs[deezerId] = job;
    else delete jobs[deezerId];
    return { jobs };
  });

const SOURCE = { label: 'la búsqueda', name: 'Fuera de tu biblioteca', to: '/buscar' };

async function playTrack(id: string) {
  const track = await api<Track>(`/tracks/${id}`);
  usePlayer.getState().playList([track], 0, { source: SOURCE });
}

async function download(t: ExternalTrack, qc: QueryClient) {
  useDownloads.setState({ latest: t.deezerId });
  const running = useDownloads.getState().jobs[t.deezerId];
  if (running && !final(running)) return; // ya se está bajando: sonará al acabar, si sigue siendo lo último pedido
  // Si mientras se baja pones otra cosa, no se te corta: solo se avisa.
  const before = usePlayer.getState().current?.id ?? null;
  try {
    let job = await api<DownloadJob>('/downloads', { method: 'POST', json: { deezerTrackId: t.deezerId } });
    setJob(t.deezerId, job);
    while (!final(job)) {
      await sleep(700);
      job = await api<DownloadJob>(`/downloads/${job.id}`);
      setJob(t.deezerId, job);
    }
    if (job.status === 'failed' || !job.trackId) {
      toast(`No se ha podido descargar «${t.title}». ${job.error ?? ''}`.trim());
      return;
    }
    // La biblioteca ha cambiado: se vuelve a pedir lo que esté en pantalla.
    void qc.invalidateQueries();
    const untouched = (usePlayer.getState().current?.id ?? null) === before;
    if (useDownloads.getState().latest === t.deezerId && untouched) await playTrack(job.trackId);
    else toast(`«${t.title}» ya está en tu biblioteca`);
    void waitForClip(job);
  } catch (e) {
    toast((e as Error).message);
  } finally {
    setJob(t.deezerId, null);
  }
}

/**
 * El videoclip se busca después de que la canción ya suena. Cuando llega, si esa canción sigue sonando, se le añade
 * sin cortar nada (el reproductor en grande lo enseña en cuanto lo sabe).
 */
async function waitForClip(job: DownloadJob) {
  for (let i = 0; i < 150 && clipPending(job); i++) {
    await sleep(2000);
    job = await api<DownloadJob>(`/downloads/${job.id}`).catch(() => job);
  }
  if (job.videoStatus !== 'done' || !job.trackId) return;
  const fresh = await api<Track>(`/tracks/${job.trackId}`).catch(() => null);
  if (fresh) usePlayer.setState((s) => (s.current?.id === fresh.id ? { current: fresh } : {}));
}

/** El ▶ de una canción de fuera: la de tu biblioteca si ya la tienes; si no, descargar (admin) o el fragmento. */
export function useExternalPlay() {
  const qc = useQueryClient();
  const admin = useSession().user?.role === 'admin';
  return {
    canDownload: admin,
    play(t: ExternalTrack) {
      if (t.trackId) {
        stopPreview();
        playTrack(t.trackId).catch((e: Error) => toast(e.message));
      } else if (admin) {
        stopPreview();
        void download(t, qc);
      } else togglePreview(t.deezerId);
    },
  };
}

/** Lo que va diciendo una descarga, para la fila y el aviso de abajo. */
export function describe(job: DownloadJob): string {
  switch (job.status) {
    case 'queued':
      return 'En cola…';
    case 'searching':
      return 'Buscando en YouTube…';
    case 'downloading':
      return `Descargando… ${Math.round(job.progress ?? 0)} %`;
    case 'tagging':
      return 'Guardando en tu biblioteca…';
    default:
      return '';
  }
}

/** Canciones de Deezer que no tienes, para el buscador (con una pausa mientras escribes). */
export function useExternalSearch(q: string) {
  return useQuery({
    queryKey: ['discover', 'search', q],
    enabled: q.length >= 2,
    staleTime: 5 * 60_000,
    retry: false,
    queryFn: async ({ signal }) => {
      await sleep(400);
      if (signal.aborted) return [];
      return (await api<{ tracks: ExternalTrack[] }>(`/discover/search?q=${encodeURIComponent(q)}`, { signal })).tracks;
    },
  });
}

export const useAdminDownloads = (enabled = true) =>
  useQuery({
    queryKey: ['admin', 'downloads'],
    enabled,
    queryFn: async () => (await api<{ items: DownloadJob[] }>('/admin/downloads')).items,
    refetchInterval: (q) => (q.state.data?.some((j) => !final(j) || clipPending(j)) ? 2000 : false),
  });

/** Borrar de la biblioteca lo que bajó OmniPlayer (o un intento fallido). */
/** Cambia el audio de una descarga por el de otro vídeo de YouTube. Si el enlace no vale, el error sube al diálogo. */
export async function replaceDownload(job: DownloadJob, link: string, qc: QueryClient) {
  await api(`/admin/downloads/${job.id}/replace`, { method: 'POST', json: { youtube: link } });
  toast(`Cambiando «${job.title}» por el otro vídeo…`);
  await qc.invalidateQueries({ queryKey: ['admin', 'downloads'] });
}

/** Una que no se encontró sola en YouTube: se descarga con el enlace que se pega. */
export async function downloadWithLink(job: DownloadJob, link: string, qc: QueryClient) {
  await api(`/admin/downloads/${job.id}/replace`, { method: 'POST', json: { youtube: link } });
  toast(`Descargando «${job.title}» con tu enlace…`);
  await qc.invalidateQueries({ queryKey: ['admin', 'downloads'] });
}

/** Pone como videoclip el de otro vídeo de YouTube (el servidor comprueba que suena como la canción). */
export async function setDownloadClip(job: DownloadJob, link: string, qc: QueryClient) {
  await api(`/admin/downloads/${job.id}/video`, { method: 'POST', json: { youtube: link } });
  toast(`Poniendo el videoclip de «${job.title}»…`);
  await qc.invalidateQueries({ queryKey: ['admin', 'downloads'] });
}

export async function removeDownloadClip(job: DownloadJob, qc: QueryClient) {
  await api(`/admin/downloads/${job.id}/video`, { method: 'DELETE' });
  toast(`Videoclip de «${job.title}» quitado`);
  await qc.invalidateQueries();
}

export async function removeDownload(job: DownloadJob, qc: QueryClient) {
  try {
    await api(`/admin/downloads/${job.id}`, { method: 'DELETE' });
    toast(job.status === 'failed' ? 'Intento quitado' : `«${job.title}» borrada de la biblioteca`);
    const player = usePlayer.getState();
    if (job.trackId && player.current?.id === job.trackId) player.next();
  } catch (e) {
    toast((e as Error).message);
  } finally {
    await qc.invalidateQueries();
  }
}
