/**
 * Sincronía de un videoclip con la canción: desde `atMs` de la canción, momento del clip = momento de la canción +
 * `offsetMs`. Varios tramos cuando el clip está montado (imágenes o pausas añadidas a mitad). Lo usan el servidor
 * (al calcularla) y los clientes (al reproducir).
 */
export interface VideoSyncPoint {
  atMs: number;
  offsetMs: number;
}

/** El desfase vigente en un momento de la canción (antes del primer tramo, el del primero). */
export function offsetAt(sync: VideoSyncPoint[], songMs: number): number {
  let offset = sync[0]?.offsetMs ?? 0;
  for (const p of sync) {
    if (p.atMs > songMs) break;
    offset = p.offsetMs;
  }
  return offset;
}
