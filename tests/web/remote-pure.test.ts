import { describe, expect, it } from 'vitest';
import type { RemoteState } from '../../src/api/devices.ts';
import type { Track } from '../../src/api/types.ts';
import { connId, deviceId, deviceInfo, deviceName, deviceStateOf, playQueueCommand, positionNow, remoteQueue, saveDeviceName } from '../../src/player/remote.ts';
import { deviceLabel } from '../../src/player/snapshot.ts';

const track = (id: string, durationMs: number | null = 1000): Track => ({ id, title: id, artist: 'A', album: 'B', albumId: 'b', artistId: 'a', trackNo: null, discNo: null, durationMs, codec: null, bitrate: null, hasCover: false, hasVideo: false, videoSync: null });

/** `Storage` en memoria, como el `localStorage` que comparten las pestañas de un navegador. */
function memoryStorage(): Storage {
  const m = new Map<string, string>();
  return {
    get length() { return m.size; },
    clear: () => m.clear(),
    getItem: (k) => m.get(k) ?? null,
    key: (i) => [...m.keys()][i] ?? null,
    removeItem: (k) => void m.delete(k),
    setItem: (k, v) => void m.set(k, String(v)),
  };
}

const CHROME_LINUX = 'Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36';
const SAFARI_IPHONE = 'Mozilla/5.0 (iPhone; CPU iPhone OS 18_1 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.1 Mobile/15E148 Safari/604.1';

describe('quién es este dispositivo', () => {
  it('Chrome en Linux es un ordenador y Safari en iPhone un móvil', () => {
    const storage = memoryStorage();
    expect(deviceInfo(CHROME_LINUX, 'abcdef12', storage)).toEqual({ id: 'abcdef12', name: 'Chrome en Linux', kind: 'computer' });
    expect(deviceInfo(SAFARI_IPHONE, 'abcdef12', storage)).toMatchObject({ name: 'Safari en iPhone', kind: 'phone' });
  });

  it('el id se crea una vez y se repite con el mismo localStorage (como dos pestañas)', () => {
    const storage = memoryStorage();
    const a = deviceId(storage);
    expect(a).toMatch(/^[A-Za-z0-9-]{8,64}$/);
    expect(deviceId(storage)).toBe(a);
    expect(storage.getItem('op.deviceId')).toBe(a);
    expect(deviceId(memoryStorage())).not.toBe(a);
  });

  it('la conexión tiene su propio id por pestaña, aparte del del dispositivo', () => {
    const local = memoryStorage();
    const tab1 = memoryStorage();
    const tab2 = memoryStorage();
    const c1 = connId(tab1);
    expect(c1).toMatch(/^[A-Za-z0-9-]{8,64}$/);
    expect(connId(tab1)).toBe(c1);
    expect(tab1.getItem('op.connId')).toBe(c1);
    expect(connId(tab2)).not.toBe(c1);
    expect(c1).not.toBe(deviceId(local));
  });

  it('el nombre es el de deviceLabel hasta que se cambia', () => {
    const storage = memoryStorage();
    expect(deviceName(CHROME_LINUX, storage)).toBe(deviceLabel(CHROME_LINUX));
    expect(saveDeviceName('  Sobremesa-PC ', storage)).toBe('Sobremesa-PC');
    expect(deviceName(CHROME_LINUX, storage)).toBe('Sobremesa-PC');
  });

  it('un nombre vacío o de más de 60 caracteres no se guarda', () => {
    const storage = memoryStorage();
    saveDeviceName('Sobremesa-PC', storage);
    expect(saveDeviceName('   ', storage)).toBeNull();
    expect(saveDeviceName('x'.repeat(61), storage)).toBeNull();
    expect(deviceName(CHROME_LINUX, storage)).toBe('Sobremesa-PC');
    expect(saveDeviceName('x'.repeat(60), storage)).toBe('x'.repeat(60));
  });
});

describe('mandar otra cola', () => {
  it('una cola enorme se recorta a 1000 alrededor de la que se elige', () => {
    const tracks = Array.from({ length: 1500 }, (_, i) => track(`t${i}`));
    const c = playQueueCommand(tracks, 1200, true);
    if (c.kind !== 'playQueue') throw new Error('no es playQueue');
    expect(c.trackIds).toHaveLength(1000);
    expect(c.trackIds[0]).toBe('t500');
    expect(c.index).toBe(700);
    expect(c.trackIds[c.index]).toBe('t1200');
    expect(c.shuffle).toBe(true);
  });

  it('al principio de una cola enorme, la ventana empieza en 0', () => {
    const tracks = Array.from({ length: 1500 }, (_, i) => track(`t${i}`));
    const c = playQueueCommand(tracks, 100, false);
    if (c.kind !== 'playQueue') throw new Error('no es playQueue');
    expect(c.trackIds[0]).toBe('t0');
    expect(c.index).toBe(100);
  });

  it('una cola corta va entera', () => {
    expect(playQueueCommand([track('a'), track('b'), track('c')], 2, false)).toEqual({ kind: 'playQueue', trackIds: ['a', 'b', 'c'], index: 2, shuffle: false });
  });
});

describe('lo que publica el que suena', () => {
  it('copia cola, orden, índice, posición redondeada hacia abajo, playing y volume', () => {
    const q = { tracks: [track('a'), track('b'), track('c')], order: [2, 0, 1], index: 1, repeat: 'all' as const, shuffle: true };
    expect(deviceStateOf(q, 12_345.9, true, 0.4)).toEqual({ trackIds: ['a', 'b', 'c'], order: [2, 0, 1], index: 1, positionMs: 12_345, playing: true, shuffle: true, repeat: 'all', volume: 0.4 });
  });

  it('sin cola no hay estado', () => {
    expect(deviceStateOf(null, 0, false, 1)).toBeNull();
  });
});

describe('lo que ven los mandos', () => {
  const remote = (over: Partial<RemoteState> = {}): RemoteState => ({ track: track('a', 60_000), index: 3, length: 10, positionMs: 5000, playing: true, shuffle: true, repeat: 'one', volume: 0.8, ...over });

  it('la cola del remoto es una sola canción, con su aleatorio y su repetición', () => {
    expect(remoteQueue(remote())).toEqual({ tracks: [track('a', 60_000)], order: [0], index: 0, shuffle: true, repeat: 'one' });
    expect(remoteQueue(remote({ track: null }))).toBeNull();
  });

  it('la posición avanza si suena y se queda quieta en pausa', () => {
    expect(positionNow(remote(), 10_000, 12_000)).toBe(7000);
    expect(positionNow(remote({ playing: false }), 10_000, 12_000)).toBe(5000);
  });

  it('nunca pasa de la duración de la canción', () => {
    expect(positionNow(remote({ track: track('a', 6000) }), 10_000, 12_000)).toBe(6000);
    expect(positionNow(remote({ track: track('a', null) }), 10_000, 12_000)).toBe(7000);
  });
});
