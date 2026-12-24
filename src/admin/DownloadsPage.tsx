import { useState } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import { Clapperboard, Download, ExternalLink, Music, X } from 'lucide-react';
import type { DownloadJob } from '../api/types.ts';
import { ConfirmDialog, PromptDialog } from '../ui/Dialog.tsx';
import { Loading, Problem } from '../ui/States.tsx';
import { externalCover } from '../library/recs.ts';
import { describe, downloadWithLink, removeDownload, removeDownloadClip, replaceDownload, setDownloadClip, useAdminDownloads } from '../library/downloads.ts';

const when = new Intl.DateTimeFormat('es-ES', { day: 'numeric', month: 'short', hour: '2-digit', minute: '2-digit' });

function Status({ job }: { job: DownloadJob }) {
  if (job.status === 'failed') return <span className="text-pink-200">{job.error ?? 'Ha fallado'}</span>;
  if (job.status !== 'done') return <span className="text-lilac">{describe(job)}</span>;
  if (!job.path) return <span>Ya la tenías: no se descargó nada</span>;
  const clip = job.videoStatus ? CLIP[job.videoStatus] : null;
  return (
    <span>
      {job.path}
      {clip && <span className={job.videoStatus === 'done' ? 'text-lilac' : ''}> · {clip}</span>}
      {job.error && <span className="text-pink-200"> · {job.error}</span>}
    </span>
  );
}

const CLIP: Record<NonNullable<DownloadJob['videoStatus']>, string> = {
  pending: 'Videoclip en cola',
  searching: 'Buscando videoclip…',
  done: 'Con videoclip',
  none: 'Sin videoclip',
  failed: 'No se pudo bajar el videoclip',
};

/** Lo que han descargado los administradores: qué, quién, cuándo y de qué vídeo. Se puede borrar. */
export function DownloadsPage() {
  const q = useAdminDownloads();
  const qc = useQueryClient();
  const [confirm, setConfirm] = useState<DownloadJob | null>(null);
  const [changing, setChanging] = useState<{ job: DownloadJob; what: 'link' | 'audio' | 'clip' } | null>(null);
  if (q.isPending) return <Loading />;
  if (q.isError) return <Problem error={q.error} />;
  const items = q.data;
  return (
    <div className="max-w-4xl">
      <p className="mb-6 text-sm text-haze">
        Canciones que OmniPlayer ha bajado de YouTube al darle al play a algo de fuera. Si alguna no es la buena, cámbiale el audio o el videoclip pegando el enlace de otro vídeo; si no encontró una, descárgala con el enlace que quieras. Borrar quita el
        archivo de la carpeta de música; tus archivos de siempre no se pueden borrar desde aquí.
      </p>
      {!items.length ? (
        <p className="text-haze">Todavía no se ha descargado nada. Busca una canción que no tengas y dale al play.</p>
      ) : (
        <ul aria-label="Descargas" className="flex flex-col">
          {items.map((j) => (
            <li key={j.id} className="flex items-center gap-3 rounded-md px-2 py-2.5 hover:bg-fog/8 md:gap-4">
              <img src={externalCover(j.deezerTrackId)} alt="" loading="lazy" className="size-11 shrink-0 rounded bg-plum-2 object-cover" />
              <span className="min-w-0 flex-1">
                <span className="block truncate font-medium">
                  {j.title} <span className="text-haze">· {j.artist}</span>
                </span>
                <span className="block truncate text-sm text-haze">
                  <Status job={j} />
                </span>
              </span>
              <span className="hidden shrink-0 text-right text-sm text-haze md:block">
                {j.userName ?? 'Alguien'}
                <br />
                {when.format(j.createdAt)}
              </span>
              {j.youtubeId ? (
                <a
                  href={`https://www.youtube.com/watch?v=${encodeURIComponent(j.youtubeId)}`}
                  target="_blank"
                  rel="noreferrer noopener"
                  aria-label={`Ver en YouTube el vídeo de ${j.title}`}
                  className="grid size-8 shrink-0 place-items-center rounded-full text-haze hover:bg-fog/10 hover:text-fog"
                >
                  <ExternalLink className="size-4" aria-hidden />
                </a>
              ) : (
                <span className="size-8 shrink-0" />
              )}
              {j.status === 'done' && j.path ? (
                <>
                  <button
                    type="button"
                    aria-label={`Cambiar el audio de ${j.title}`}
                    title="Cambiar el audio"
                    onClick={() => setChanging({ job: j, what: 'audio' })}
                    className="grid size-8 shrink-0 place-items-center rounded-full text-haze hover:bg-fog/10 hover:text-fog"
                  >
                    <Music className="size-4" aria-hidden />
                  </button>
                  <button
                    type="button"
                    aria-label={`Cambiar el videoclip de ${j.title}`}
                    title="Cambiar el videoclip"
                    disabled={j.videoStatus === 'pending' || j.videoStatus === 'searching'}
                    onClick={() => setChanging({ job: j, what: 'clip' })}
                    className="grid size-8 shrink-0 place-items-center rounded-full text-haze hover:bg-fog/10 hover:text-fog disabled:opacity-40"
                  >
                    <Clapperboard className="size-4" aria-hidden />
                  </button>
                </>
              ) : j.status === 'failed' ? (
                <>
                  <button
                    type="button"
                    aria-label={`Descargar ${j.title} con un enlace`}
                    title="Descargar con un enlace de YouTube"
                    onClick={() => setChanging({ job: j, what: 'link' })}
                    className="grid size-8 shrink-0 place-items-center rounded-full text-haze hover:bg-fog/10 hover:text-fog"
                  >
                    <Download className="size-4" aria-hidden />
                  </button>
                  <span className="size-8 shrink-0" />
                </>
              ) : (
                <span className="w-16 shrink-0" />
              )}
              {(j.status === 'failed' || (j.status === 'done' && j.path)) ? (
                <button
                  type="button"
                  aria-label={j.status === 'failed' ? `Quitar el intento de ${j.title}` : `Borrar ${j.title} de la biblioteca`}
                  onClick={() => (j.status === 'failed' ? void removeDownload(j, qc) : setConfirm(j))}
                  className="grid size-8 shrink-0 place-items-center rounded-full text-haze hover:bg-fog/10 hover:text-fog"
                >
                  <X className="size-4" aria-hidden />
                </button>
              ) : (
                <span className="size-8 shrink-0" />
              )}
            </li>
          ))}
        </ul>
      )}
      {changing?.what === 'link' && (
        <PromptDialog
          title="Descargar con un enlace"
          label="Enlace de YouTube"
          hint={<>Se descarga el audio de ese vídeo como «{changing.job.title}» de {changing.job.artist}, con sus datos de Deezer, y se busca su videoclip.</>}
          confirm="Descargar"
          maxLength={500}
          onSubmit={(link) => downloadWithLink(changing.job, link, qc)}
          onClose={() => setChanging(null)}
        />
      )}
      {changing?.what === 'audio' && (
        <PromptDialog
          title="Cambiar el audio"
          label="Enlace de YouTube"
          hint={<>«{changing.job.title}» de {changing.job.artist} sonará con el audio de ese vídeo. Se quedan sus escuchas, sus me gusta y sus listas, y se vuelve a buscar su videoclip.</>}
          confirm="Cambiar"
          maxLength={500}
          onSubmit={(link) => replaceDownload(changing.job, link, qc)}
          onClose={() => setChanging(null)}
        />
      )}
      {changing?.what === 'clip' && (
        <PromptDialog
          title="Cambiar el videoclip"
          label="Enlace de YouTube"
          hint={<>El vídeo se usa sin su sonido; solo se pone si suena como «{changing.job.title}», para poder sincronizarlo.</>}
          confirm="Cambiar"
          maxLength={500}
          onSubmit={(link) => setDownloadClip(changing.job, link, qc)}
          extra={changing.job.videoStatus === 'done' ? { label: 'Quitar el videoclip', onClick: () => removeDownloadClip(changing.job, qc) } : undefined}
          onClose={() => setChanging(null)}
        />
      )}
      {confirm && (
        <ConfirmDialog
          title="Borrar de la biblioteca"
          message={<>Se borrará el archivo de «{confirm.title}» ({confirm.path}). Desaparece de la biblioteca de todos y de sus listas.</>}
          confirm="Borrar"
          onConfirm={() => removeDownload(confirm, qc)}
          onClose={() => setConfirm(null)}
        />
      )}
    </div>
  );
}
