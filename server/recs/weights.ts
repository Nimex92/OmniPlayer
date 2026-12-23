/** Piezas puras de las recomendaciones (fase 3): géneros, nombres, pesos y azar con semilla. */

const FAMILY_BY_WORD: Record<string, string> = {
  rap: 'Hip-hop', hip: 'Hip-hop', hop: 'Hip-hop', hiphop: 'Hip-hop', trap: 'Hip-hop',
  rock: 'Rock', alternative: 'Rock', alternativo: 'Rock', metal: 'Rock', punk: 'Rock', grunge: 'Rock',
  house: 'Electrónica', dance: 'Electrónica', club: 'Electrónica', electronic: 'Electrónica', electronica: 'Electrónica',
  electrónica: 'Electrónica', edm: 'Electrónica', techno: 'Electrónica', trance: 'Electrónica',
  pop: 'Pop',
  rnb: 'R&B', soul: 'R&B',
};

/**
 * Familias de un género tal cual viene en las etiquetas: «Rap/Hip Hop» y «Hip-Hop» son la misma (Hip-hop);
 * «Dance, Club, Pop, RnB» son tres. Lo desconocido se queda como está. Solo para calcular: no cambia ninguna etiqueta.
 */
export function genreFamilies(genre: string | null): string[] {
  if (!genre?.trim()) return [];
  const out: string[] = [];
  const add = (f: string) => !out.includes(f) && out.push(f);
  for (const part of genre.replace(/r\s*&\s*b/gi, 'rnb').split(/[,/;&]/)) {
    const token = part.trim();
    if (!token) continue;
    const families = token
      .toLowerCase()
      .split(/[\s\-_.]+/)
      .map((w) => FAMILY_BY_WORD[w])
      .filter((f): f is string => !!f);
    if (families.length) families.forEach(add);
    else add(token);
  }
  return out;
}

/** Clave para comparar nombres de artista: sin mayúsculas, acentos ni signos; «&» cuenta como «and». */
export function nameKey(name: string): string {
  return name
    .normalize('NFD')
    .replace(/\p{M}/gu, '')
    .toLowerCase()
    .replace(/&/g, ' and ')
    .replace(/[^\p{L}\p{N}]+/gu, '');
}

const DAY = 86_400_000;

/** Lo que vale una escucha según su antigüedad: hoy 1, hace un mes 0,5, hace dos 0,25… */
export const playWeight = (ageMs: number) => 0.5 ** (Math.max(0, ageMs) / (30 * DAY));

/** Generador de números entre 0 y 1 que repite la misma serie para la misma semilla. */
export function seeded(seed: string): () => number {
  let h1 = 0xdeadbeef ^ seed.length;
  let h2 = 0x41c6ce57 ^ seed.length;
  for (let i = 0; i < seed.length; i++) {
    const ch = seed.charCodeAt(i);
    h1 = Math.imul(h1 ^ ch, 2654435761);
    h2 = Math.imul(h2 ^ ch, 1597334677);
  }
  let a = (Math.imul(h1 ^ (h1 >>> 16), 2246822507) ^ Math.imul(h2 ^ (h2 >>> 13), 3266489909)) >>> 0;
  return () => {
    a = (a + 0x6d2b79f5) >>> 0;
    let t = a;
    t = Math.imul(t ^ (t >>> 15), t | 1);
    t ^= t + Math.imul(t ^ (t >>> 7), t | 61);
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
}

/** Sorteo de hasta `n` elementos sin repetir; cuanto más peso, más probable. Peso 0 solo sale si no hay más. */
export function weightedSample<T>(items: T[], weight: (t: T) => number, n: number, rnd: () => number): T[] {
  return items
    .map((item) => {
      const w = weight(item);
      // Efraimidis–Spirakis: clave = u^(1/w); los de peso 0 van detrás, en orden de sorteo.
      return { item, key: w > 0 ? rnd() ** (1 / w) : -1 - rnd() };
    })
    .toSorted((a, b) => b.key - a.key)
    .slice(0, Math.max(0, n))
    .map((x) => x.item);
}

/** Reordena para no poner el mismo artista dos veces seguidas cuando se puede; si no, respeta el orden. */
export function spreadArtists<T>(items: T[], key: (t: T) => string): T[] {
  const left = [...items];
  const out: T[] = [];
  let last: string | null = null;
  while (left.length) {
    const count = new Map<string, number>();
    for (const it of left) count.set(key(it), (count.get(key(it)) ?? 0) + 1);
    let pick = -1;
    for (let i = 0; i < left.length; i++) {
      const k = key(left[i]!);
      if (k === last) continue;
      if (pick < 0 || count.get(k)! > count.get(key(left[pick]!))!) pick = i;
    }
    if (pick < 0) pick = 0;
    const [it] = left.splice(pick, 1);
    out.push(it!);
    last = key(it!);
  }
  return out;
}

const madrid = new Intl.DateTimeFormat('en-CA', { timeZone: 'Europe/Madrid', year: 'numeric', month: '2-digit', day: '2-digit' });

/** Fecha (AAAA-MM-DD) en España: el «día» del mix. */
export const madridDate = (now: number) => madrid.format(now);
