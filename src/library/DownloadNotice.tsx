import { Loader2 } from 'lucide-react';
import { describe, useDownloads } from './downloads.ts';

/** Encima del reproductor, mientras se baja lo último que has pedido: qué y cómo va. */
export function DownloadNotice() {
  const job = useDownloads((s) => (s.latest !== null ? s.jobs[s.latest] : undefined));
  if (!job || job.status === 'done' || job.status === 'failed') return null;
  return (
    <p
      role="status"
      aria-label="Descarga en curso"
      className="fixed bottom-[calc(12.5rem+env(safe-area-inset-bottom))] left-1/2 z-40 flex max-w-[calc(100vw-2rem)] -translate-x-1/2 items-center gap-2.5 rounded-full bg-plum-3 py-2 pr-4 pl-3 text-sm shadow-xl shadow-black/50 ring-1 ring-lilac/30 md:bottom-40"
    >
      <Loader2 className="size-4 shrink-0 animate-spin text-lilac" aria-hidden />
      <span className="min-w-0 truncate">
        <span className="font-semibold">{job.title}</span> <span className="text-haze">· {describe(job)}</span>
      </span>
    </p>
  );
}
