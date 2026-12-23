import { api, ApiError } from '../api/client.ts';

export const CHUNK = 4 * 1024 * 1024;

export type UploadOutcome =
  | { status: 'added'; path: string }
  | { status: 'duplicate'; path?: string }
  | { status: 'rejected'; reason: string };

/**
 * Sube un archivo por trozos. Si ya se había empezado (misma ruta y tamaño), el servidor dice cuánto tiene
 * y se sigue desde ahí: basta con volver a elegir el archivo tras una recarga o un corte.
 */
export async function uploadFile(file: File, relativePath: string, onProgress: (sent: number) => void, signal?: AbortSignal): Promise<UploadOutcome> {
  const { id, received } = await api<{ id: string; received: number }>('/admin/uploads', {
    method: 'POST',
    json: { name: file.name, relativePath, size: file.size },
  });
  let offset = received;
  onProgress(offset);
  while (offset < file.size) {
    signal?.throwIfAborted();
    const body = file.slice(offset, offset + CHUNK);
    try {
      ({ received: offset } = await api<{ received: number }>(`/admin/uploads/${id}?offset=${offset}`, {
        method: 'PUT',
        body,
        headers: { 'content-type': 'application/octet-stream' },
        signal,
      }));
    } catch (e) {
      // Desincronizados (p. ej. un trozo llegó pero no la respuesta): seguir desde lo que tiene el servidor.
      if (e instanceof ApiError && e.status === 409 && typeof e.data.received === 'number') offset = e.data.received;
      else throw e;
    }
    onProgress(offset);
  }
  return api<UploadOutcome>(`/admin/uploads/${id}/complete`, { method: 'POST' });
}

/** Recorre lo arrastrado (archivos y carpetas) y devuelve cada archivo con su ruta relativa. */
export async function filesFromDrop(items: DataTransferItemList): Promise<{ file: File; path: string }[]> {
  const out: { file: File; path: string }[] = [];
  const walk = async (entry: FileSystemEntry, prefix: string): Promise<void> => {
    if (entry.isFile) {
      const file = await new Promise<File>((res, rej) => (entry as FileSystemFileEntry).file(res, rej));
      out.push({ file, path: prefix + file.name });
    } else if (entry.isDirectory) {
      const reader = (entry as FileSystemDirectoryEntry).createReader();
      for (;;) {
        const batch = await new Promise<FileSystemEntry[]>((res, rej) => reader.readEntries(res, rej));
        if (!batch.length) break;
        for (const e of batch) await walk(e, `${prefix}${entry.name}/`);
      }
    }
  };
  const entries = [...items].map((i) => i.webkitGetAsEntry()).filter((e): e is FileSystemEntry => !!e);
  for (const e of entries) await walk(e, '');
  return out;
}
