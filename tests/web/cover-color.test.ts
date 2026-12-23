import { describe, expect, it } from 'vitest';
import { pickColor, FALLBACK_COLOR } from '../../src/ui/coverColor.ts';

/** Una imagen de n píxeles a partir de una lista de colores [r, g, b] repetidos. */
function pixels(...parts: [number, [number, number, number]][]): Uint8ClampedArray {
  const out: number[] = [];
  for (const [n, [r, g, b]] of parts) for (let i = 0; i < n; i++) out.push(r, g, b, 255);
  return new Uint8ClampedArray(out);
}
const hue = (c: string) => Number(/^hsl\((\d+)/.exec(c)![1]);
const light = (c: string) => Number(/(\d+)%\)$/.exec(c)![1]);

describe('color de la carátula', () => {
  it('una portada roja da un rojo oscuro para el fondo', () => {
    const c = pickColor(pixels([576, [220, 30, 40]]));
    expect(hue(c) <= 5 || hue(c) >= 350).toBe(true);
    expect(light(c)).toBeLessThanOrEqual(42);
    expect(light(c)).toBeGreaterThanOrEqual(24);
  });

  it('el color vivo gana al gris aunque haya más gris', () => {
    const c = pickColor(pixels([400, [128, 128, 128]], [176, [30, 80, 220]]));
    expect(hue(c)).toBeGreaterThan(200);
    expect(hue(c)).toBeLessThan(240);
  });

  it('una portada en blanco y negro da un tono neutro, no un color inventado', () => {
    const c = pickColor(pixels([288, [10, 10, 10]], [288, [240, 240, 240]]));
    expect(c).toMatch(/^hsl\(\d+ [0-9]% /);
  });

  it('sin píxeles útiles, el color de la marca', () => {
    expect(pickColor(new Uint8ClampedArray())).toBe(FALLBACK_COLOR);
  });
});
