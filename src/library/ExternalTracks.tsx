import { Loader2, Pause, Play } from 'lucide-react';
import type { ExternalTrack } from '../api/types.ts';
import { usePreview } from '../player/preview.ts';
import { formatTime } from '../ui/format.ts';
import { Equalizer } from './TrackList.tsx';
import { externalCover } from './recs.ts';
import { describe, useDownloads, useExternalPlay } from './downloads.ts';

/**
 * Canción de fuera de tu biblioteca. El ▶: si ya la tienes, la tuya; si eres administrador, se descarga y suena;
 * si no, el fragmento de 30 s.
 */
function ExternalRow({ t, line, play, canDownload }: { t: ExternalTrack; line: string; play: (t: ExternalTrack) => void; canDownload: boolean }) {
  const previewing = usePreview((s) => s.id === t.deezerId && s.playing);
  const job = useDownloads((s) => s.jobs[t.deezerId]);
  const busy = !!job && job.status !== 'done' && job.status !== 'failed';
  const mode = t.trackId ? 'own' : canDownload ? 'download' : 'preview';
  const label = busy ? `Descargando ${t.title}` : mode === 'preview' ? `${previewing ? 'Pausar' : 'Escuchar'} fragmento de ${t.title}` : `Reproducir ${t.title}`;
  const hint = mode === 'download' ? 'Se descarga a tu biblioteca y suena' : mode === 'preview' ? 'Fragmento de 30 segundos' : 'Ya está en tu biblioteca';
  return (
    <li className="flex items-center gap-3 rounded-md px-2 py-2 transition-colors hover:bg-fog/8 md:gap-4 md:px-4">
      <button
        type="button"
        onClick={() => play(t)}
        disabled={busy}
        aria-label={label}
        title={hint}
        className={`grid size-10 shrink-0 place-items-center rounded-full transition enabled:hover:scale-105 ${previewing ? 'bg-fog text-ink' : busy ? 'bg-lilac/20 text-lilac' : 'bg-fog/10 text-fog hover:bg-fog/20'}`}
      >
        {busy ? <Loader2 className="size-4 animate-spin" aria-hidden /> : previewing ? <Pause className="size-4 fill-current" aria-hidden /> : <Play className="size-4 translate-x-px fill-current" aria-hidden />}
      </button>
      <img src={externalCover(t.deezerId)} alt="" loading="lazy" className="size-11 shrink-0 rounded bg-plum-2 object-cover" />
      <span className="min-w-0 flex-1">
        <span className={`flex items-center gap-2 truncate font-medium ${previewing ? 'text-lilac' : ''}`}>
          {previewing && <Equalizer playing />}
          <span className="truncate">{t.title}</span>
        </span>
        {busy ? (
          <span role="status" className="block truncate text-sm text-lilac">
            {describe(job)}
          </span>
        ) : (
          <span className="block truncate text-sm text-haze">{line}</span>
        )}
      </span>
      {t.trackId && <span className="hidden shrink-0 rounded-full bg-lilac/15 px-2.5 py-1 text-xs font-semibold text-lilac sm:inline">En tu biblioteca</span>}
      <span className="hidden w-10 text-right text-sm text-haze tabular-nums md:block">{formatTime(t.durationMs)}</span>
    </li>
  );
}

/** Canciones de fuera: las de un artista (`artist`) o las del buscador (con artista en cada fila). */
export function ExternalTrackList({ label, tracks, showArtist = false }: { label: string; tracks: ExternalTrack[]; showArtist?: boolean }) {
  const { play, canDownload } = useExternalPlay();
  return (
    <ul aria-label={label} className="flex flex-col">
      {tracks.map((t) => (
        <ExternalRow key={t.deezerId} t={t} line={showArtist ? `${t.artist} • ${t.album}` : t.album} play={play} canDownload={canDownload} />
      ))}
    </ul>
  );
}
