import { btnMd, secondaryButton } from '../ui/Field.tsx';
import { useRef, useState, type DragEvent } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import { FolderUp, Upload } from 'lucide-react';
import { filesFromDrop, uploadFile, type UploadOutcome } from './uploader.ts';

interface Item {
  key: string;
  path: string;
  size: number;
  sent: number;
  state: 'waiting' | 'uploading' | 'done' | 'error';
  outcome?: UploadOutcome;
  error?: string;
}

const PARALLEL = 2;
const mb = (b: number) => `${(b / 1e6).toLocaleString('es-ES', { maximumFractionDigits: 1 })} MB`;

function describe(i: Item): string {
  if (i.state === 'waiting') return 'Esperando';
  if (i.state === 'uploading') return `Subiendo, ${Math.floor((i.sent / i.size) * 100)} %`;
  if (i.state === 'error') return `Error: ${i.error}`;
  const o = i.outcome!;
  if (o.status === 'added') return `Añadida en ${o.path}`;
  if (o.status === 'duplicate') return `Ya estaba en la biblioteca${o.path ? ` (${o.path})` : ''}`;
  return `Rechazada: ${o.reason}`;
}

export function UploadPage() {
  const qc = useQueryClient();
  const [items, setItems] = useState<Item[]>([]);
  const [over, setOver] = useState(false);
  const files = useRef(new Map<string, File>());
  const running = useRef(0);
  const queue = useRef<string[]>([]);

  const update = (key: string, patch: Partial<Item>) => setItems((list) => list.map((i) => (i.key === key ? { ...i, ...patch } : i)));

  const pump = () => {
    while (running.current < PARALLEL && queue.current.length) {
      const key = queue.current.shift()!;
      const file = files.current.get(key)!;
      running.current++;
      update(key, { state: 'uploading' });
      uploadFile(file, key.split('\n')[0]!, (sent) => update(key, { sent }))
        .then((outcome) => update(key, { state: 'done', outcome, sent: file.size }))
        .catch((e: Error) => update(key, { state: 'error', error: e.message }))
        .finally(() => {
          running.current--;
          files.current.delete(key);
          if (!queue.current.length && running.current === 0) {
            // La biblioteca ha cambiado: que se vuelva a pedir.
            void qc.invalidateQueries({ predicate: (q) => q.queryKey[0] !== 'me' });
          }
          pump();
        });
    }
  };

  const add = (list: { file: File; path: string }[]) => {
    const fresh = list.filter(({ file, path }) => !files.current.has(`${path}\n${file.size}`));
    for (const { file, path } of fresh) {
      const key = `${path}\n${file.size}`;
      files.current.set(key, file);
      queue.current.push(key);
    }
    setItems((prev) => [...prev, ...fresh.map(({ file, path }) => ({ key: `${path}\n${file.size}`, path, size: file.size, sent: 0, state: 'waiting' as const }))]);
    pump();
  };

  const onDrop = async (e: DragEvent) => {
    e.preventDefault();
    setOver(false);
    add(await filesFromDrop(e.dataTransfer.items));
  };

  const fromInput = (list: FileList | null) => add([...(list ?? [])].map((file) => ({ file, path: file.webkitRelativePath || file.name })));

  const total = items.reduce((n, i) => n + i.size, 0);
  const sent = items.reduce((n, i) => n + i.sent, 0);
  const active = items.some((i) => i.state === 'waiting' || i.state === 'uploading');

  return (
    <div className="flex max-w-3xl flex-col gap-6">
      <div
        onDragOver={(e) => {
          e.preventDefault();
          setOver(true);
        }}
        onDragLeave={() => setOver(false)}
        onDrop={onDrop}
        className={`flex flex-col items-center gap-4 rounded-3xl border-2 border-dashed px-6 py-12 text-center ${over ? 'border-orchid bg-orchid/10' : 'border-line'}`}
      >
        <Upload className="size-10 text-violet" aria-hidden />
        <div>
          <p className="text-lg font-semibold">Arrastra aquí canciones o carpetas</p>
          <p className="text-sm text-haze">FLAC, MP3, M4A, OGG, Opus o WAV. Se ordenan solas por artista y álbum según sus etiquetas.</p>
        </div>
        <div className="flex flex-wrap justify-center gap-3">
          <label className="bg-brand flex cursor-pointer items-center gap-2 rounded-full px-5 py-2.5 font-semibold text-white focus-within:outline-2 focus-within:outline-orchid">
            <Upload className="size-4" aria-hidden /> Elegir archivos
            <input type="file" multiple accept="audio/*,.flac,.mp3,.m4a,.ogg,.opus,.wav" className="sr-only" onChange={(e) => fromInput(e.target.files)} />
          </label>
          <label className={`${secondaryButton} ${btnMd} cursor-pointer focus-within:outline-2 focus-within:outline-orchid`}>
            <FolderUp className="size-4" aria-hidden /> Elegir carpeta
            <input type="file" className="sr-only" {...{ webkitdirectory: '' }} onChange={(e) => fromInput(e.target.files)} />
          </label>
        </div>
      </div>

      {items.length > 0 && (
        <div>
          <p className="mb-3 text-sm text-haze" role="status">
            {active ? `Subiendo: ${mb(sent)} de ${mb(total)}.` : `Terminado: ${items.length} ${items.length === 1 ? 'archivo' : 'archivos'}.`} Si se corta, vuelve a elegir los mismos archivos y seguirá donde se quedó.
          </p>
          <ul aria-label="Subidas" className="flex flex-col divide-y divide-line/60 rounded-md bg-plum-2">
            {items.map((i) => (
              <li key={i.key} className="px-4 py-3">
                <div className="flex items-baseline justify-between gap-4">
                  <span className="min-w-0 truncate font-medium">{i.path}</span>
                  <span className="shrink-0 text-xs text-haze">{mb(i.size)}</span>
                </div>
                <p className={`text-sm ${i.state === 'error' || i.outcome?.status === 'rejected' ? 'text-pink-200' : 'text-haze'}`}>{describe(i)}</p>
                {i.state === 'uploading' && (
                  <div className="mt-2 h-1 rounded-full bg-line" aria-hidden>
                    <div className="bg-brand h-full rounded-full" style={{ width: `${(i.sent / i.size) * 100}%` }} />
                  </div>
                )}
              </li>
            ))}
          </ul>
        </div>
      )}
    </div>
  );
}
