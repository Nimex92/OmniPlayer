import { describe, expect, it } from 'vitest';
import { genreFamilies, madridDate, nameKey, playWeight, seeded, spreadArtists, weightedSample } from '../../server/recs/weights.ts';

const DAY = 86_400_000;

describe('familias de género', () => {
  it('agrupa las grafías del mismo género', () => {
    for (const g of ['Rap/Hip-Hop', 'Rap/Hip Hop', 'Hip-Hop', 'Rap', 'hip hop', 'Trap']) expect(genreFamilies(g)).toEqual(['Hip-hop']);
  });
  it('varias familias en un mismo género, sin repetir', () => {
    expect(genreFamilies('Dance, Club, Pop, RnB')).toEqual(['Electrónica', 'Pop', 'R&B']);
    expect(genreFamilies('Pop, Rock')).toEqual(['Pop', 'Rock']);
    expect(genreFamilies('Alternative-Rock')).toEqual(['Rock']);
  });
  it('lo desconocido se queda como está y sin género no hay familia', () => {
    expect(genreFamilies('Flamenco')).toEqual(['Flamenco']);
    expect(genreFamilies(null)).toEqual([]);
    expect(genreFamilies('  ')).toEqual([]);
  });
});

describe('clave de nombre', () => {
  it('ignora mayúsculas, acentos, signos y «&»', () => {
    expect(nameKey('Ñandú')).toBe(nameKey('nandu'));
    expect(nameKey('Piter-G')).toBe(nameKey('piter g'));
    expect(nameKey('Simon & Garfunkel')).toBe(nameKey('Simon and Garfunkel'));
    expect(nameKey('AC/DC')).toBe('acdc');
  });
});

describe('peso de una escucha', () => {
  it('hoy vale 1, hace un mes la mitad', () => {
    expect(playWeight(0)).toBe(1);
    expect(playWeight(30 * DAY)).toBeCloseTo(0.5);
    expect(playWeight(60 * DAY)).toBeCloseTo(0.25);
  });
});

describe('azar con semilla', () => {
  it('la misma semilla da la misma serie y otra semilla otra', () => {
    const a = seeded('u1|2026-12-24');
    const b = seeded('u1|2026-12-24');
    const c = seeded('u1|2026-12-25');
    const sa = [a(), a(), a()];
    expect([b(), b(), b()]).toEqual(sa);
    expect([c(), c(), c()]).not.toEqual(sa);
    expect(sa.every((x) => x >= 0 && x < 1)).toBe(true);
  });
});

describe('sorteo ponderado', () => {
  it('sin repetir, como mucho n, y lo de más peso sale más', () => {
    const items = ['a', 'b', 'c', 'd'];
    let heavy = 0;
    for (let i = 0; i < 200; i++) {
      const got = weightedSample(items, (x) => (x === 'a' ? 50 : 1), 2, seeded(String(i)));
      expect(new Set(got).size).toBe(got.length);
      expect(got.length).toBe(2);
      if (got.includes('a')) heavy++;
    }
    expect(heavy).toBeGreaterThan(180);
    expect(weightedSample(items, () => 1, 10, seeded('x'))).toHaveLength(4);
    expect(weightedSample(items, () => 0, 2, seeded('x'))).toHaveLength(2);
  });
});

describe('repartir artistas', () => {
  it('no deja el mismo artista dos veces seguidas si se puede', () => {
    const list = ['A1', 'A2', 'A3', 'B1', 'B2', 'C1'];
    const out = spreadArtists(list, (x) => x[0]!);
    expect(out.toSorted()).toEqual(list.toSorted());
    for (let i = 1; i < out.length; i++) expect(out[i]![0]).not.toBe(out[i - 1]![0]);
  });
  it('con un solo artista no se atasca', () => {
    expect(spreadArtists(['A1', 'A2', 'A3'], (x) => x[0]!)).toHaveLength(3);
  });
});

describe('fecha en España', () => {
  it('a las 23:30 UTC de diciembre ya es el día siguiente en Madrid', () => {
    expect(madridDate(Date.UTC(2026, 11, 24, 23, 30))).toBe('2026-12-25');
    expect(madridDate(Date.UTC(2026, 11, 24, 12, 0))).toBe('2026-12-24');
  });
});
