import { useQuery, useQueryClient } from '@tanstack/react-query';
import { RefreshCw } from 'lucide-react';
import { api } from '../api/client.ts';
import { plural } from '../ui/format.ts';
import { Loading, Problem } from '../ui/States.tsx';

interface LibraryStatus {
  tracks: number;
  artists: number;
  albums: number;
  bytes: number;
  scanning: boolean;
  lastScan: { added: number; updated: number; removed: number; problems: number; durationMs: number; at: number } | null;
}

const gb = (b: number) => (b >= 1e9 ? `${(b / 1e9).toLocaleString('es-ES', { maximumFractionDigits: 1 })} GB` : `${Math.round(b / 1e6)} MB`);

export function LibraryPage() {
  const qc = useQueryClient();
  const status = useQuery({
    queryKey: ['admin', 'library'],
    queryFn: () => api<LibraryStatus>('/admin/library'),
    refetchInterval: (q) => (q.state.data?.scanning ? 1000 : false),
  });
  const problems = useQuery({ queryKey: ['admin', 'problems'], queryFn: () => api<{ items: { path: string; problem: string }[] }>('/admin/library/problems') });

  const rescan = async () => {
    await api('/admin/library/scan', { method: 'POST' });
    await qc.invalidateQueries({ queryKey: ['admin'] });
    // La biblioteca ha cambiado: que se vuelva a pedir todo.
    await qc.invalidateQueries({ predicate: (q) => q.queryKey[0] !== 'admin' && q.queryKey[0] !== 'me' });
  };

  if (status.isPending) return <Loading />;
  if (status.isError) return <Problem error={status.error} />;
  const s = status.data;
  return (
    <div className="flex max-w-3xl flex-col gap-10">
      <div>
        <h2 className="mb-2 text-xl font-bold">Biblioteca</h2>
        <p className="text-lg">
          {plural(s.tracks, 'canción', 'canciones')}, {plural(s.artists, 'artista', 'artistas')} y {plural(s.albums, 'álbum', 'álbumes')}. Ocupan {gb(s.bytes)}.
        </p>
        <p className="mt-1 text-sm text-haze">
          {s.scanning
            ? 'Escaneando la carpeta de música…'
            : s.lastScan
              ? `Último escaneo: ${new Date(s.lastScan.at).toLocaleString('es-ES')}. ${s.lastScan.added} nuevas, ${s.lastScan.updated} actualizadas, ${s.lastScan.removed} quitadas.`
              : 'Aún no se ha escaneado la carpeta de música.'}
        </p>
        <button type="button" onClick={rescan} disabled={s.scanning} className="mt-4 flex items-center gap-2 rounded-full border border-line px-5 py-2.5 font-semibold disabled:opacity-50">
          <RefreshCw className={`size-4 ${s.scanning ? 'animate-spin' : ''}`} aria-hidden /> Volver a escanear
        </button>
      </div>

      <div>
        <h2 className="mb-2 text-xl font-bold">Archivos con problemas</h2>
        {problems.data?.items.length === 0 && <p className="text-haze">No hay archivos con problemas.</p>}
        {!!problems.data?.items.length && (
          <>
            <p className="mb-3 text-sm text-haze">Suenan igual, pero se muestran con el nombre del archivo o están repetidos. En una fase futura podrás corregirlos desde aquí.</p>
            <ul aria-label="Archivos con problemas" className="flex flex-col divide-y divide-line/60 rounded-xl bg-plum-2">
              {problems.data.items.map((p) => (
                <li key={`${p.path}-${p.problem}`} className="flex items-center justify-between gap-4 px-4 py-2.5 text-sm">
                  <span className="min-w-0 truncate">{p.path}</span>
                  <span className="shrink-0 text-haze">{p.problem}</span>
                </li>
              ))}
            </ul>
          </>
        )}
      </div>
    </div>
  );
}
