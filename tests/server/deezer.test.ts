import { describe, expect, it } from 'vitest';
import { openDatabase } from '../../server/db.ts';
import { makeDeezer } from '../../server/recs/deezer.ts';
import { nameKey } from '../../server/recs/weights.ts';
import { fakeDeezer } from '../fixtures/fake-deezer.ts';
import { tmpDir } from './helpers.ts';
import { join } from 'node:path';

const DAY = 86_400_000;

function setup() {
  const dir = tmpDir();
  const db = openDatabase(join(dir, 'db.sqlite'));
  const fake = fakeDeezer();
  let clock = Date.UTC(2026, 11, 24);
  const dz = makeDeezer(db, { base: 'http://deezer.test', dir, fetch: fake.fetch, now: () => clock, delayMs: 0 });
  return { db, fake, dz, advance: (ms: number) => (clock += ms) };
}

describe('cliente de Deezer', () => {
  it('encuentra el artista por nombre aunque cambie la grafía, y lo recuerda', async () => {
    const { fake, dz } = setup();
    expect(await dz.artistId('LINKIN park')).toBe(92);
    expect(await dz.artistId('Linkin Park')).toBe(92);
    expect(fake.calls.filter((c) => c.startsWith('/search')).length).toBe(1);
  });

  it('si no hay uno con el mismo nombre, null (y también se recuerda)', async () => {
    const { fake, dz } = setup();
    expect(await dz.artistId('Linkin')).toBeNull(); // «Linkin Park» contiene «linkin», pero no es el mismo nombre
    expect(await dz.artistId('Linkin')).toBeNull();
    expect(fake.calls.length).toBe(1);
  });

  it('un fallo no se guarda: la siguiente vez se vuelve a preguntar', async () => {
    const { fake, dz } = setup();
    fake.down = true;
    await expect(dz.artistId('Linkin Park')).rejects.toThrow();
    fake.down = false;
    expect(await dz.artistId('Linkin Park')).toBe(92);
  });

  it('una respuesta con «error» cuenta como fallo', async () => {
    const { dz } = setup();
    await expect(dz.artist(12345)).rejects.toThrow();
  });

  it('las respuestas se guardan 7 días', async () => {
    const { fake, dz, advance } = setup();
    await dz.related(92);
    await dz.related(92);
    expect(fake.calls.filter((c) => c.includes('/related')).length).toBe(1);
    advance(8 * DAY);
    await dz.related(92);
    expect(fake.calls.filter((c) => c.includes('/related')).length).toBe(2);
  });

  it('los parecidos de lo ya consultado se leen sin salir a internet', async () => {
    const { fake, dz } = setup();
    expect(dz.relatedKeys(nameKey('Linkin Park'))).toEqual([]);
    await dz.warmUp(['Linkin Park', 'Nadie Conocido']);
    const before = fake.calls.length;
    expect(dz.relatedKeys(nameKey('Linkin Park'))).toEqual(['sum41', 'evanescence', 'paparoach', 'theoffspring']);
    expect(fake.calls.length).toBe(before);
  });

  it('las peticiones van de una en una', async () => {
    const { db } = setup();
    let inFlight = 0;
    let max = 0;
    const slow = fakeDeezer();
    const dz = makeDeezer(db, {
      base: 'http://deezer.test',
      dir: tmpDir(),
      delayMs: 0,
      fetch: async (...args) => {
        inFlight++;
        max = Math.max(max, inFlight);
        await new Promise((r) => setTimeout(r, 5));
        inFlight--;
        return slow.fetch(...args);
      },
    });
    await Promise.all([dz.artist(92), dz.artist(93), dz.artist(94), dz.related(92)]);
    expect(max).toBe(1);
  });

  it('archivos (fotos, fragmentos) solo de Deezer y sus CDN; se guardan en disco', async () => {
    const { fake, dz } = setup();
    const path = await dz.file('http://deezer.test/img/artist-94.jpg', 'jpg');
    expect(path).toMatch(/\.jpg$/);
    await dz.file('http://deezer.test/img/artist-94.jpg', 'jpg');
    expect(fake.calls.filter((c) => c.startsWith('/img')).length).toBe(1);
    await expect(dz.file('http://evil.test/x.jpg', 'jpg')).rejects.toThrow();
    await expect(dz.file('https://e-cdns-images.dzcdn.net.evil.test/x.jpg', 'jpg')).rejects.toThrow();
  });
});
