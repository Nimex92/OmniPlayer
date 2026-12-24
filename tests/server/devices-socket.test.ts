import { afterAll, afterEach, beforeAll, describe, expect, it } from 'vitest';
import WebSocket from 'ws';
import { DEVICES_PATH, type DeviceInfo, type DeviceState, type ServerMessage } from '../../src/api/devices.ts';
import type { Playback } from '../../src/api/types.ts';
import { scanLibrary } from '../../server/scanner/scan.ts';
import { makeAudio } from '../fixtures/make-audio.ts';
import { listen, makeTestApp, tmpDir } from './helpers.ts';

let t: ReturnType<typeof makeTestApp>;
let server: Awaited<ReturnType<typeof listen>>;
let trackIds: string[];
const open: WebSocket[] = [];

beforeAll(async () => {
  const music = tmpDir();
  for (const [i, title] of ['Uno', 'Dos'].entries()) {
    makeAudio(music, `B/${i}.flac`, { freq: 400 + i * 41, seconds: 1, tags: { title, artist: 'Banda', album: 'Disco', track: String(i + 1) } });
  }
  t = makeTestApp({ musicDir: music, devices: { helloTimeoutMs: 200, sweepEveryMs: 50 } });
  await scanLibrary(t.db, t.config);
  trackIds = (t.db.prepare('SELECT id FROM tracks ORDER BY title DESC').all() as { id: string }[]).map((r) => r.id); // Uno, Dos
  server = await listen(t.app);
});

afterEach(() => {
  for (const ws of open.splice(0)) ws.terminate();
});

afterAll(async () => {
  await server.close();
});

interface Client {
  ws: WebSocket;
  msgs: ServerMessage[];
  /** El primer mensaje de ese tipo (que cumpla `ok`) desde la última llamada a `next` de ese tipo. */
  next<K extends ServerMessage['type']>(type: K, ok?: (m: Extract<ServerMessage, { type: K }>) => boolean): Promise<Extract<ServerMessage, { type: K }>>;
  closed: Promise<number>;
  send(msg: unknown): void;
}

function connect(headers: Record<string, string>): Client {
  const ws = new WebSocket(`${server.url}${DEVICES_PATH}`, { headers });
  open.push(ws);
  const msgs: ServerMessage[] = [];
  const waiters: (() => void)[] = [];
  const seen = new Map<string, number>();
  ws.on('message', (data) => {
    msgs.push(JSON.parse(String(data)) as ServerMessage);
    waiters.splice(0).forEach((w) => w());
  });
  ws.on('error', () => {});
  const closed = new Promise<number>((resolve) => ws.on('close', (code) => resolve(code)));
  return {
    ws,
    msgs,
    closed,
    send: (msg) => {
      const go = () => ws.send(JSON.stringify(msg));
      if (ws.readyState === WebSocket.OPEN) go();
      else ws.once('open', go);
    },
    next(type, ok = () => true) {
      return new Promise((resolve, reject) => {
        const timer = setTimeout(() => reject(new Error(`sin mensaje ${type}; llegaron ${JSON.stringify(msgs.map((m) => m.type))}`)), 2000);
        const check = () => {
          const from = seen.get(type) ?? 0;
          const i = msgs.findIndex((m, j) => j >= from && m.type === type && ok(m as never));
          if (i < 0) return void waiters.push(check);
          seen.set(type, i + 1);
          clearTimeout(timer);
          resolve(msgs[i] as never);
        };
        check();
      });
    },
  };
}

const bearer = (token: string) => ({ authorization: `Bearer ${token}` });
let n = 0;
const device = (name: string): DeviceInfo => ({ id: `equipo-${++n}-0000`, name, kind: 'computer' });
const hello = (c: Client, d: DeviceInfo) => c.send({ type: 'hello', device: d });
const playing = (over: Partial<DeviceState> = {}): DeviceState => ({
  trackIds, order: [0, 1], index: 0, positionMs: 5000, playing: true, shuffle: false, repeat: 'off', volume: 0.8, ...over,
});

/** El estado HTTP con el que el servidor rechaza la subida a WebSocket. */
const rejected = (c: Client) =>
  new Promise<number>((resolve, reject) => {
    c.ws.on('unexpected-response', (_req, res) => resolve(res.statusCode ?? 0));
    c.ws.on('open', () => reject(new Error('se ha abierto')));
  });

describe('GET /devices/socket', () => {
  it('sin sesión, 401', async () => {
    expect(await rejected(connect({}))).toBe(401);
  });

  it('con cookie desde otro origen, 403; desde el mismo, abre', async () => {
    const u = await t.createUser();
    const cookie = `op_session=${u.token}`;
    expect(await rejected(connect({ cookie, origin: 'https://malo.test' }))).toBe(403);
    const ok = connect({ cookie, origin: server.url.replace('ws:', 'http:') });
    const d = device('Chrome en Linux');
    hello(ok, d);
    expect((await ok.next('devices')).devices).toEqual([d]);
  });

  it('dos dispositivos de la misma cuenta se ven y otra cuenta no', async () => {
    const u1 = await t.createUser();
    const u2 = await t.createUser();
    const [dA, dB, dC] = [device('A'), device('B'), device('C')];
    const a = connect(bearer(u1.token));
    hello(a, dA);
    await a.next('devices');
    const b = connect(bearer(u1.token));
    hello(b, dB);
    expect((await b.next('devices')).devices.map((d) => d.id)).toEqual([dA.id, dB.id]);
    const c = connect(bearer(u2.token));
    hello(c, dC);
    expect((await c.next('devices')).devices.map((d) => d.id)).toEqual([dC.id]);
    await a.next('devices', (m) => m.devices.length === 2);
    expect(a.msgs.some((m) => m.type === 'devices' && m.devices.some((d) => d.id === dC.id))).toBe(false);
  });

  it('una orden llega al que suena', async () => {
    const u = await t.createUser();
    const a = connect(bearer(u.token));
    hello(a, device('A'));
    await a.next('devices');
    a.send({ type: 'state', state: playing() });
    await a.next('devices', (m) => m.here);
    const b = connect(bearer(u.token));
    hello(b, device('B'));
    expect((await b.next('state')).state.track?.title).toBe('Uno');
    b.send({ type: 'command', command: { kind: 'next' } });
    expect(await a.next('command')).toEqual({ type: 'command', command: { kind: 'next' } });
  });

  it('un mensaje que no vale después del hello: error, sin cerrar', async () => {
    const u = await t.createUser();
    const a = connect(bearer(u.token));
    hello(a, device('A'));
    await a.next('devices');
    a.send({ type: 'state', state: { nada: 1 } });
    expect(await a.next('error')).toEqual({ type: 'error', message: 'Mensaje no válido.' });
    expect(a.ws.readyState).toBe(WebSocket.OPEN);
  });

  it('sin hello a tiempo se cierra con 4001', async () => {
    const u = await t.createUser();
    expect(await connect(bearer(u.token)).closed).toBe(4001);
  });

  it('si lo primero no es un hello, se cierra con 4001', async () => {
    const u = await t.createUser();
    const a = connect(bearer(u.token));
    a.send({ type: 'pong' });
    expect(await a.closed).toBe(4001);
  });

  it('un mensaje de más de 256 KiB cierra con 1009', async () => {
    const u = await t.createUser();
    const a = connect(bearer(u.token));
    hello(a, device('A'));
    await a.next('devices');
    a.send({ type: 'rename', name: 'x'.repeat(256 * 1024) });
    expect(await a.closed).toBe(1009);
  });

  it('más de 100 mensajes en 10 s cierra con 4429', async () => {
    const u = await t.createUser();
    const a = connect(bearer(u.token));
    hello(a, device('A'));
    await a.next('devices');
    for (let i = 0; i < 101; i++) a.send({ type: 'pong' });
    expect(await a.closed).toBe(4429);
  });

  it('más de 20 conexiones de una cuenta: la siguiente se cierra con 4008', async () => {
    const u = await t.createUser();
    const d = device('Pestañas');
    for (let i = 0; i < 20; i++) {
      const c = connect(bearer(u.token));
      hello(c, d);
      await c.next('devices');
    }
    const extra = connect(bearer(u.token));
    hello(extra, d);
    expect(await extra.closed).toBe(4008);
  });

  it('cerrar sesión cierra el canal con 4401', async () => {
    const u = await t.createUser();
    const a = connect(bearer(u.token));
    hello(a, device('A'));
    await a.next('devices');
    const start = Date.now();
    expect((await t.request('/api/v1/auth/logout', { method: 'POST', token: u.token })).status).toBe(200);
    expect(await a.closed).toBe(4401);
    expect(Date.now() - start).toBeLessThanOrEqual(1000);
  });

  it('si el que suena se va, /me/playback no cambia', async () => {
    const u = await t.createUser();
    const put = await t.request('/api/v1/me/playback', {
      method: 'PUT', token: u.token,
      json: { trackIds, order: [0, 1], index: 1, positionMs: 1234, shuffle: false, repeat: 'off', device: 'Firefox en Linux' },
    });
    expect(put.status).toBe(204);
    const before = ((await (await t.request('/api/v1/me/playback', { token: u.token })).json()) as { playback: Playback }).playback;

    const a = connect(bearer(u.token));
    hello(a, device('A'));
    await a.next('devices');
    a.send({ type: 'state', state: playing({ positionMs: 90_000 }) });
    await a.next('devices', (m) => m.here);
    const b = connect(bearer(u.token));
    hello(b, device('B'));
    await b.next('state');
    a.ws.close();
    const ended = await b.next('ended');
    expect(ended.playback?.positionMs).toBe(90_000);

    const after = ((await (await t.request('/api/v1/me/playback', { token: u.token })).json()) as { playback: Playback }).playback;
    expect(after.updatedAt).toBe(before.updatedAt);
    expect(after.positionMs).toBe(before.positionMs);
  });
});
