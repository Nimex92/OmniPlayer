/** 3:07, o 1:02:03 si pasa de una hora. */
export function formatTime(ms: number | null | undefined): string {
  if (ms == null || !Number.isFinite(ms) || ms < 0) return '–:––';
  const total = Math.floor(ms / 1000);
  const h = Math.floor(total / 3600);
  const m = Math.floor((total % 3600) / 60);
  const s = String(total % 60).padStart(2, '0');
  return h ? `${h}:${String(m).padStart(2, '0')}:${s}` : `${m}:${s}`;
}

/** «48 min» o «1 h 12 min». */
export function formatLength(ms: number): string {
  const min = Math.round(ms / 60_000);
  return min >= 60 ? `${Math.floor(min / 60)} h ${min % 60} min` : `${min} min`;
}

export const plural = (n: number, one: string, many: string) => `${n} ${n === 1 ? one : many}`;

/** «2 listas públicas · 0 escuchas este mes»; sin las escuchas (perfil de otra persona) solo la primera parte. */
export function profileLine(publicCount: number, playsThisMonth?: number): string {
  const lists = plural(publicCount, 'lista pública', 'listas públicas');
  return playsThisMonth === undefined ? lists : `${lists} · ${plural(playsThisMonth, 'escucha', 'escuchas')} este mes`;
}
