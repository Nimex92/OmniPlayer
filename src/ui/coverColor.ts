import { useEffect, useState } from 'react';
import { coverUrl } from '../api/client.ts';

/** Violeta oscuro de la marca: para canciones sin carátula. */
export const FALLBACK_COLOR = 'hsl(262 45% 30%)';

const BUCKETS = 12;

function rgbToHsl(r: number, g: number, b: number): [number, number, number] {
  const rn = r / 255;
  const gn = g / 255;
  const bn = b / 255;
  const max = Math.max(rn, gn, bn);
  const min = Math.min(rn, gn, bn);
  const l = (max + min) / 2;
  const d = max - min;
  if (d === 0) return [0, 0, l];
  const s = d / (1 - Math.abs(2 * l - 1));
  let h: number;
  if (max === rn) h = ((gn - bn) / d) % 6;
  else if (max === gn) h = (bn - rn) / d + 2;
  else h = (rn - gn) / d + 4;
  return [(h * 60 + 360) % 360, s, l];
}

const clamp = (v: number, lo: number, hi: number) => Math.min(hi, Math.max(lo, v));

/**
 * El color de fondo para una carátula (píxeles RGBA): el tono con más peso, donde pesan más los colores vivos
 * que los grises, oscurecido para que el texto blanco se lea encima. Si la portada es casi gris, un tono neutro.
 */
export function pickColor(data: Uint8ClampedArray): string {
  const hue = Array.from({ length: BUCKETS }, () => ({ w: 0, r: 0, g: 0, b: 0 }));
  const all = { w: 0, r: 0, g: 0, b: 0 };
  for (let i = 0; i + 3 < data.length; i += 4) {
    if (data[i + 3]! < 128) continue;
    const r = data[i]!;
    const g = data[i + 1]!;
    const b = data[i + 2]!;
    const [h, s, l] = rgbToHsl(r, g, b);
    all.w += 1;
    all.r += r;
    all.g += g;
    all.b += b;
    // Los píxeles casi negros o casi blancos no dicen nada del color.
    if (l < 0.08 || l > 0.94 || s < 0.15) continue;
    const w = s * s * (1 - Math.abs(2 * l - 1));
    const bucket = hue[Math.floor(h / (360 / BUCKETS)) % BUCKETS]!;
    bucket.w += w;
    bucket.r += r * w;
    bucket.g += g * w;
    bucket.b += b * w;
  }
  if (all.w === 0) return FALLBACK_COLOR;
  const best = hue.reduce((a, b) => (b.w > a.w ? b : a));
  // Un color que apenas aparece no manda: hace falta algo de presencia.
  if (best.w < all.w * 0.02) {
    const [h, s] = rgbToHsl(all.r / all.w, all.g / all.w, all.b / all.w);
    return `hsl(${Math.round(h)} ${Math.round(clamp(s, 0, 0.09) * 100)}% 22%)`;
  }
  const [h, s, l] = rgbToHsl(best.r / best.w, best.g / best.w, best.b / best.w);
  return `hsl(${Math.round(h)} ${Math.round(clamp(s, 0.35, 0.7) * 100)}% ${Math.round(clamp(l, 0.24, 0.4) * 100)}%)`;
}

const cache = new Map<string, string>();

/** Color de fondo sacado de la carátula de una canción (se calcula una vez por canción). */
export function useCoverColor(trackId: string | null): string {
  const [color, setColor] = useState(() => (trackId && cache.get(trackId)) || FALLBACK_COLOR);
  useEffect(() => {
    if (!trackId) return setColor(FALLBACK_COLOR);
    const hit = cache.get(trackId);
    if (hit) return setColor(hit);
    let live = true;
    const img = new Image();
    img.decoding = 'async';
    img.addEventListener('load', () => {
      const canvas = document.createElement('canvas');
      canvas.width = canvas.height = 24;
      const ctx = canvas.getContext('2d', { willReadFrequently: true });
      if (!ctx) return;
      ctx.drawImage(img, 0, 0, 24, 24);
      const c = pickColor(ctx.getImageData(0, 0, 24, 24).data);
      cache.set(trackId, c);
      if (live) setColor(c);
    });
    img.addEventListener('error', () => live && setColor(FALLBACK_COLOR));
    img.src = coverUrl(trackId, 200);
    return () => {
      live = false;
    };
  }, [trackId]);
  return color;
}
