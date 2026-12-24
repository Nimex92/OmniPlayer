import { beforeEach, describe, expect, it } from 'vitest';
import type { DeviceInfo, DeviceState, ServerMessage } from '../../src/api/devices.ts';
import type { Playback, Track } from '../../src/api/types.ts';
import { makeHub, type DeviceConn, type Hub } from '../../server/devices/hub.ts';
import type { SavedQueue } from '../../server/me/playback.ts';

interface FakeConn extends DeviceConn {
  name: string;
  sent: ServerMessage[];
  closed: { code: number; reason: string } | null;
}

const track = (id: string): Track => ({
  id, title: id.toUpperCase(), artist: 'Banda', album: 'Disco', albumId: 'RGlzY28', artistId: 'QmFuZGE', trackNo: 1, discNo: 1,
  durationMs: 200_000, codec: 'flac', bitrate: 1000, hasCover: false, hasVideo: false, videoSync: null,
});
const library = new Map(['t1', 't2', 't3'].map((id) => [id, track(id)]));
const T1 = library.get('t1')!;
const T2 = library.get('t2')!;

let clock: number;
let saved: Map<string, Playback>;
let invalid: Set<string>;
let hub: Hub;

const conn = (name: string, sessionHash = `s-${name}`): FakeConn => {
  const c: FakeConn = {
    name,
    sessionHash,
    sent: [],
    closed: null,
    send: (m) => c.sent.push(m),
    close: (code, reason) => {
      c.closed = { code, reason };
    },
  };
  return c;
};
const info = (id: string, name = `Equipo ${id}`): DeviceInfo => ({ id, name, kind: 'computer' });
const lastOf = <K extends ServerMessage['type']>(c: FakeConn, type: K) =>
  c.sent.filter((m): m is Extract<ServerMessage, { type: K }> => m.type === type).at(-1);
const ofType = <K extends ServerMessage['type']>(c: FakeConn, type: K) => c.sent.filter((m) => m.type === type);
const ids = (c: FakeConn) => lastOf(c, 'devices')?.devices.map((d) => d.id);
const clear = (...cs: FakeConn[]) => cs.forEach((c) => (c.sent = []));
const st = (over: Partial<DeviceState> = {}): DeviceState => ({
  trackIds: ['t1', 't2'], order: [0, 1], index: 0, positionMs: 1000, playing: true, shuffle: false, repeat: 'off', volume: 1, ...over,
});

beforeEach(() => {
  clock = 0;
  saved = new Map();
  invalid = new Set();
  hub = makeHub({
    now: () => clock,
    tracks: (list) => list.flatMap((id) => library.get(id) ?? []),
    playback: (q: SavedQueue) => ({
      tracks: q.trackIds.flatMap((id) => library.get(id) ?? []),
      order: q.order, index: q.index, positionMs: q.positionMs, shuffle: q.shuffle, repeat: q.repeat, device: q.device, updatedAt: q.updatedAt,
    }),
    saved: (userId) => saved.get(userId) ?? null,
    sessionValid: (h) => !invalid.has(h),
  });
});

/** u1: A y B; u2: C. */
const three = () => {
  const A = conn('A'), B = conn('B'), C = conn('C');
  hub.join('u1', info('A'), A);
  hub.join('u1', info('B'), B);
  hub.join('u2', info('C'), C);
  return { A, B, C };
};

describe('hub de dispositivos', () => {
  it('cada cuenta ve solo sus dispositivos', () => {
    const { A, C } = three();
    expect(lastOf(A, 'devices')).toEqual({ type: 'devices', devices: [info('A'), info('B')], activeId: null, here: false });
    expect(lastOf(C, 'devices')).toEqual({ type: 'devices', devices: [info('C')], activeId: null, here: false });
    expect(hub.size()).toBe(3);
  });

  it('varias pestañas con el mismo id son un solo dispositivo', () => {
    const A1 = conn('A1'), A2 = conn('A2'), B = conn('B');
    hub.join('u1', info('A'), A1);
    hub.join('u1', info('A'), A2);
    hub.join('u1', info('B'), B);
    expect(ids(A1)).toEqual(['A', 'B']);
    expect(ids(B)).toEqual(['A', 'B']);
    expect(hub.view('u1').devices).toEqual([info('A'), info('B')]);
  });

  it('el que empieza a sonar pasa a activo y los demás de su cuenta reciben su estado', () => {
    const { A, B, C } = three();
    clear(A, B, C);
    hub.receive('u1', A, { type: 'state', state: st() });
    expect(lastOf(A, 'devices')).toMatchObject({ activeId: 'A', here: true });
    expect(lastOf(B, 'devices')).toMatchObject({ activeId: 'A', here: false });
    expect(lastOf(B, 'state')).toEqual({
      type: 'state', deviceId: 'A',
      state: { track: T1, index: 0, length: 2, positionMs: 1000, playing: true, shuffle: false, repeat: 'off', volume: 1 },
    });
    expect(ofType(A, 'state')).toEqual([]);
    expect(C.sent).toEqual([]);
    expect(hub.view('u1')).toMatchObject({ activeId: 'A', activeConn: A });
  });

  it('un estado en pausa de quien no suena no cambia nada', () => {
    const { A, B } = three();
    clear(A, B);
    hub.receive('u1', A, { type: 'state', state: st({ playing: false }) });
    expect(A.sent).toEqual([]);
    expect(B.sent).toEqual([]);
    expect(hub.view('u1').activeId).toBeNull();
  });

  it('progress de quien no es el activo se ignora', () => {
    const { A, B } = three();
    hub.receive('u1', A, { type: 'state', state: st() });
    clear(A, B);
    hub.receive('u1', B, { type: 'progress', positionMs: 5000, playing: true });
    expect(A.sent).toEqual([]);
    expect(B.sent).toEqual([]);
  });

  it('progress del activo actualiza el estado, lo reparte y el traspaso arranca desde ahí', () => {
    const { A, B } = three();
    hub.receive('u1', A, { type: 'state', state: st() });
    clear(A, B);
    hub.receive('u1', A, { type: 'progress', positionMs: 90_000, playing: true });
    expect(lastOf(B, 'state')?.state).toMatchObject({ track: T1, positionMs: 90_000, playing: true });
    expect(ofType(A, 'state')).toEqual([]);
    hub.receive('u1', B, { type: 'transfer', to: 'B' });
    expect(lastOf(B, 'takeover')?.playback?.positionMs).toBe(90_000);
    expect(lastOf(B, 'takeover')?.play).toBe(true);
  });

  it('el último que empieza a sonar gana', () => {
    const { A, B } = three();
    hub.receive('u1', A, { type: 'state', state: st() });
    clear(A, B);
    hub.receive('u1', B, { type: 'state', state: st({ index: 1 }) });
    expect(lastOf(A, 'devices')).toMatchObject({ activeId: 'B', here: false });
    expect(lastOf(B, 'devices')).toMatchObject({ activeId: 'B', here: true });
    expect(lastOf(A, 'state')).toMatchObject({ deviceId: 'B', state: { track: T2, index: 1 } });
  });

  it('dos pestañas del mismo equipo: gana la última', () => {
    const A1 = conn('A1'), A2 = conn('A2');
    hub.join('u1', info('A'), A1);
    hub.join('u1', info('A'), A2);
    hub.receive('u1', A1, { type: 'state', state: st() });
    expect(lastOf(A2, 'devices')).toMatchObject({ activeId: 'A', here: false });
    clear(A1, A2);
    hub.receive('u1', A2, { type: 'state', state: st({ positionMs: 3000 }) });
    expect(lastOf(A1, 'devices')).toMatchObject({ activeId: 'A', here: false });
    expect(lastOf(A2, 'devices')).toMatchObject({ activeId: 'A', here: true });
    expect(lastOf(A1, 'state')).toMatchObject({ deviceId: 'A', state: { positionMs: 3000 } });
    expect(ofType(A2, 'state')).toEqual([]);
  });

  it('la orden va a la pestaña que suena, o si no a la última usada', () => {
    const A1 = conn('A1'), A2 = conn('A2'), B = conn('B');
    clock = 1;
    hub.join('u1', info('A'), A1);
    clock = 2;
    hub.join('u1', info('A'), A2);
    clock = 3;
    hub.join('u1', info('B'), B);
    hub.receive('u1', A2, { type: 'state', state: st() });
    clear(A1, A2, B);
    hub.receive('u1', B, { type: 'command', command: { kind: 'next' } });
    expect(A2.sent).toEqual([{ type: 'command', command: { kind: 'next' } }]);
    expect(A1.sent).toEqual([]);
    expect(B.sent).toEqual([]);

    // Sin nada sonando: B se la queda y luego la pasa a A; va a la pestaña de A usada más tarde.
    const fresh = makeHub({ now: () => clock, tracks: () => [], playback: () => null, saved: () => null, sessionValid: () => true });
    const X1 = conn('X1'), X2 = conn('X2'), Y = conn('Y');
    clock = 10;
    fresh.join('u1', info('X'), X1);
    clock = 11;
    fresh.join('u1', info('X'), X2);
    fresh.join('u1', info('Y'), Y);
    clock = 12;
    fresh.receive('u1', Y, { type: 'transfer', to: 'X' });
    expect(lastOf(X2, 'takeover')).toEqual({ type: 'takeover', playback: null, play: false });
    expect(lastOf(X1, 'takeover')).toBeUndefined();
    clear(X1, X2, Y);
    fresh.receive('u1', Y, { type: 'command', command: { kind: 'play' } });
    expect(X2.sent).toEqual([{ type: 'command', command: { kind: 'play' } }]);
    clock = 13;
    fresh.receive('u1', X1, { type: 'transfer', to: 'X' }); // ya es el activo: nada
    expect(X1.sent).toEqual([]);
    clear(X1, X2, Y);
    // Aunque X1 se haya usado más tarde, la orden sigue yendo a la que recibió el traspaso.
    fresh.receive('u1', Y, { type: 'command', command: { kind: 'play' } });
    expect(X2.sent).toEqual([{ type: 'command', command: { kind: 'play' } }]);
    expect(X1.sent).toEqual([]);
  });

  it('con la pestaña activa en pausa, las órdenes de otra pestaña del mismo equipo van a la activa', () => {
    const A1 = conn('A1'), A2 = conn('A2');
    clock = 1;
    hub.join('u1', info('A'), A1);
    hub.join('u1', info('A'), A2);
    hub.receive('u1', A1, { type: 'state', state: st() });
    clock = 2;
    hub.receive('u1', A1, { type: 'state', state: st({ playing: false }) });
    clear(A1, A2);
    clock = 3;
    hub.receive('u1', A2, { type: 'command', command: { kind: 'seek', positionMs: 5000 } });
    clock = 4;
    hub.receive('u1', A2, { type: 'command', command: { kind: 'play' } });
    expect(A1.sent).toEqual([
      { type: 'command', command: { kind: 'seek', positionMs: 5000 } },
      { type: 'command', command: { kind: 'play' } },
    ]);
    expect(A2.sent).toEqual([]);
  });

  it('cerrar la pestaña que suena no quita el equipo', () => {
    const A1 = conn('A1'), A2 = conn('A2'), B = conn('B');
    hub.join('u1', info('A'), A1);
    hub.join('u1', info('A'), A2);
    hub.join('u1', info('B'), B);
    hub.receive('u1', A1, { type: 'state', state: st() });
    clear(A1, A2, B);
    hub.leave('u1', A1);
    for (const c of [A2, B]) {
      expect(lastOf(c, 'devices')).toEqual({ type: 'devices', devices: [info('A'), info('B')], activeId: null, here: false });
      expect(lastOf(c, 'ended')?.playback).toMatchObject({ tracks: [T1, T2], positionMs: 1000 });
    }
    expect(A1.sent).toEqual([]);
    hub.leave('u1', A2);
    expect(ids(B)).toEqual(['B']);
    expect(hub.size()).toBe(1);
  });

  it('cambiar el nombre lo ven todos al momento', () => {
    const A1 = conn('A1'), A2 = conn('A2'), B = conn('B'), C = conn('C');
    hub.join('u1', info('A'), A1);
    hub.join('u1', info('A'), A2);
    hub.join('u1', info('B'), B);
    hub.join('u2', info('C'), C);
    clear(A1, A2, B, C);
    hub.receive('u1', A1, { type: 'rename', name: 'Sobremesa-PC' });
    for (const c of [A1, A2, B]) expect(lastOf(c, 'devices')?.devices[0]).toEqual({ id: 'A', name: 'Sobremesa-PC', kind: 'computer' });
    expect(C.sent).toEqual([]);
  });

  it('las órdenes van solo al que suena; playQueue llega con las canciones', () => {
    const { A, B } = three();
    clear(A, B);
    hub.receive('u1', B, { type: 'command', command: { kind: 'pause' } });
    expect(B.sent).toEqual([{ type: 'error', message: 'No hay ningún dispositivo sonando.' }]);
    hub.receive('u1', A, { type: 'state', state: st() });
    clear(A, B);
    hub.receive('u1', B, { type: 'command', command: { kind: 'playQueue', trackIds: ['t1', 'borrada', 't2'], index: 1, shuffle: false } });
    expect(A.sent).toEqual([{ type: 'command', command: { kind: 'playQueue', tracks: [T1, T2], index: 1, shuffle: false } }]);
    expect(B.sent).toEqual([]);
    clear(A, B);
    hub.receive('u1', B, { type: 'command', command: { kind: 'playQueue', trackIds: ['borrada', 'otra'], index: 0, shuffle: true } });
    expect(B.sent).toEqual([{ type: 'error', message: 'Esas canciones ya no están.' }]);
    expect(A.sent).toEqual([]);
  });

  it('una orden o un traspaso no cruzan de cuenta', () => {
    const { A, B, C } = three();
    hub.receive('u1', A, { type: 'state', state: st() });
    clear(A, B, C);
    hub.receive('u2', C, { type: 'command', command: { kind: 'pause' } });
    hub.receive('u2', C, { type: 'transfer', to: 'A' });
    expect(C.sent).toEqual([
      { type: 'error', message: 'No hay ningún dispositivo sonando.' },
      { type: 'error', message: 'Ese dispositivo ya no está conectado.' },
    ]);
    expect(A.sent).toEqual([]);
    expect(B.sent).toEqual([]);
  });

  it('pasar la música: el nuevo recibe la cola, el punto y la pausa', () => {
    const { A, B } = three();
    clock = 5000;
    hub.receive('u1', A, { type: 'state', state: st({ positionMs: 42_000, playing: true }) });
    hub.receive('u1', A, { type: 'state', state: st({ positionMs: 42_000, playing: false }) });
    clear(A, B);
    hub.receive('u1', B, { type: 'transfer', to: 'B' });
    expect(lastOf(A, 'devices')).toMatchObject({ activeId: 'B', here: false });
    expect(lastOf(B, 'devices')).toMatchObject({ activeId: 'B', here: true });
    expect(B.sent.at(-1)).toEqual({
      type: 'takeover',
      playback: { tracks: [T1, T2], order: [0, 1], index: 0, positionMs: 42_000, shuffle: false, repeat: 'off', device: 'Equipo A', updatedAt: 5000 },
      play: false,
    });
    expect(lastOf(A, 'takeover')).toBeUndefined();

    // Sin estado publicado: lo guardado en /me/playback.
    const pb: Playback = { tracks: [T2], order: [0], index: 0, positionMs: 7, shuffle: false, repeat: 'one', device: 'Móvil', updatedAt: 1 };
    saved.set('u2', pb);
    const C = conn('C2'), D = conn('D');
    hub.join('u2', info('C'), C);
    hub.join('u2', info('D'), D);
    hub.receive('u2', C, { type: 'transfer', to: 'D' });
    expect(lastOf(D, 'takeover')).toEqual({ type: 'takeover', playback: pb, play: false });
    // Ya es el activo: nada.
    clear(C, D);
    hub.receive('u2', C, { type: 'transfer', to: 'D' });
    expect(C.sent).toEqual([]);
    expect(D.sent).toEqual([]);
  });

  it('si el que suena se va, los demás reciben ended con lo último en pausa', () => {
    const { A, B } = three();
    hub.receive('u1', A, { type: 'state', state: st({ positionMs: 61_000, index: 1 }) });
    clear(A, B);
    hub.leave('u1', A);
    expect(B.sent).toEqual([
      { type: 'devices', devices: [info('B')], activeId: null, here: false },
      { type: 'ended', playback: { tracks: [T1, T2], order: [0, 1], index: 1, positionMs: 61_000, shuffle: false, repeat: 'off', device: 'Equipo A', updatedAt: 0 } },
    ]);
    expect(hub.view('u1')).toEqual({ devices: [info('B')], activeId: null, activeConn: null });
    // Volver a irse no hace nada.
    clear(B);
    hub.leave('u1', A);
    expect(B.sent).toEqual([]);
  });

  it('el barrido manda ping y quita a quien lleva 40 s callado', () => {
    const { A, B, C } = three();
    clear(A, B, C);
    clock = 15_000;
    hub.sweep();
    for (const c of [A, B, C]) expect(c.sent).toEqual([{ type: 'ping' }]);
    hub.receive('u1', A, { type: 'pong' });
    hub.receive('u2', C, { type: 'pong' });
    clear(A, B, C);
    clock = 40_001;
    hub.sweep();
    expect(B.closed).toEqual({ code: 4002, reason: expect.any(String) });
    expect(A.closed).toBeNull();
    expect(ids(A)).toEqual(['A']);
    expect(lastOf(A, 'ping')).toBeDefined();
    expect(hub.size()).toBe(2);
  });

  it('sesión que ya no vale: 4401', () => {
    const { A, B } = three();
    invalid.add('s-A');
    clear(A, B);
    hub.sweep();
    expect(A.closed).toEqual({ code: 4401, reason: expect.any(String) });
    expect(B.closed).toBeNull();
    expect(ids(B)).toEqual(['B']);
  });

  it('como mucho 20 conexiones por cuenta', () => {
    for (let i = 0; i < 20; i++) expect(hub.join('u1', info(i % 2 ? 'A' : `D${i}`), conn(`c${i}`))).toBe('ok');
    expect(hub.join('u1', info('A'), conn('extra'))).toBe('full');
    expect(hub.join('u2', info('A'), conn('otra'))).toBe('ok');
    expect(hub.size()).toBe(21);
  });

  it('una reconexión con la misma conexión sustituye a la vieja y sigue siendo la activa', () => {
    const { A, B } = three();
    const A1 = conn('A1'), A2 = conn('A2');
    hub.leave('u1', A);
    hub.join('u1', info('A'), A1, 'pestana-0001');
    hub.join('u1', info('A'), A2, 'pestana-0002');
    hub.receive('u1', A1, { type: 'state', state: st() });
    clear(A1, A2, B);
    const A1b = conn('A1b');
    expect(hub.join('u1', info('A'), A1b, 'pestana-0001')).toBe('ok');
    expect(A1.closed).toEqual({ code: 4002, reason: expect.any(String) });
    expect(hub.view('u1')).toMatchObject({ activeId: 'A', activeConn: A1b });
    expect(lastOf(A1b, 'devices')).toEqual({ type: 'devices', devices: [info('B'), info('A')], activeId: 'A', here: true });
    expect(lastOf(A2, 'devices')).toMatchObject({ activeId: 'A', here: false });
    expect(lastOf(B, 'devices')).toMatchObject({ activeId: 'A', here: false });
    for (const c of [A1, A1b, A2, B]) expect(ofType(c, 'ended')).toEqual([]);
    expect(hub.size()).toBe(4);
    // El cierre de la vieja llega después: no cambia nada.
    clear(A1b, A2, B);
    hub.leave('u1', A1);
    expect([...A1b.sent, ...A2.sent, ...B.sent]).toEqual([]);
    // Las órdenes van a la nueva.
    hub.receive('u1', B, { type: 'command', command: { kind: 'next' } });
    expect(A1b.sent).toEqual([{ type: 'command', command: { kind: 'next' } }]);
  });
});
