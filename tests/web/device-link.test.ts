import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { CLOSE, DEVICES_PATH, type ClientMessage, type DeviceInfo, type ServerMessage } from '../../src/api/devices.ts';
import { DeviceLink, socketUrl, type LinkStatus, type SocketLike } from '../../src/player/deviceLink.ts';

class FakeSocket implements SocketLike {
  sent: ClientMessage[] = [];
  closed: number[] = [];
  onopen: (() => void) | null = null;
  onmessage: ((e: { data: string }) => void) | null = null;
  onclose: ((e: { code: number }) => void) | null = null;
  readonly url: string;
  constructor(url: string) { this.url = url; }
  send(data: string) { this.sent.push(JSON.parse(data) as ClientMessage); }
  close(code = 1000) { this.closed.push(code); }
  /** Lo que hace el servidor. */
  open() { this.onopen?.(); }
  receive(msg: ServerMessage) { this.onmessage?.({ data: JSON.stringify(msg) }); }
  drop(code = 1006) { this.onclose?.({ code }); }
}

const device: DeviceInfo = { id: 'abcdef12', name: 'Chrome en Linux', kind: 'computer' };

function setup(over: { device?: () => DeviceInfo } = {}) {
  const sockets: FakeSocket[] = [];
  const messages: ServerMessage[] = [];
  const statuses: LinkStatus[] = [];
  const onUnauthorized = vi.fn();
  const link = new DeviceLink({
    url: 'wss://musica.test/api/v1/devices/socket',
    conn: 'conn-tab-1',
    device: over.device ?? (() => device),
    onMessage: (m) => messages.push(m),
    onStatus: (s) => statuses.push(s),
    onUnauthorized,
    open: (url) => {
      const s = new FakeSocket(url);
      sockets.push(s);
      return s;
    },
  });
  const last = () => sockets.at(-1)!;
  return { link, sockets, messages, statuses, onUnauthorized, last };
}

beforeEach(() => vi.useFakeTimers());
afterEach(() => vi.useRealTimers());

describe('la conexión de la web con el canal de dispositivos', () => {
  it('al abrir manda hello con el dispositivo', () => {
    const { link, sockets, last, statuses } = setup();
    link.start();
    expect(sockets).toHaveLength(1);
    expect(last().url).toBe('wss://musica.test/api/v1/devices/socket');
    expect(statuses).toEqual(['connecting']);
    last().open();
    expect(last().sent).toEqual([{ type: 'hello', device, conn: 'conn-tab-1' }]);
    expect(statuses).toEqual(['connecting', 'open']);
  });

  it('contesta pong al ping y no lo pasa a onMessage', () => {
    const { link, last, messages } = setup();
    link.start();
    last().open();
    last().receive({ type: 'ping' });
    expect(last().sent.at(-1)).toEqual({ type: 'pong' });
    expect(messages).toEqual([]);
    const devices: ServerMessage = { type: 'devices', devices: [device], activeId: null, here: false };
    last().receive(devices);
    expect(messages).toEqual([devices]);
  });

  it('40 s sin nada: cierra y reconecta', () => {
    const { link, sockets, last } = setup();
    link.start();
    last().open();
    vi.advanceTimersByTime(20_000);
    last().receive({ type: 'ping' }); // cualquier mensaje reinicia la cuenta
    vi.advanceTimersByTime(39_999);
    expect(sockets[0]!.closed).toEqual([]);
    vi.advanceTimersByTime(1);
    expect(sockets[0]!.closed).toHaveLength(1);
    expect(sockets).toHaveLength(1);
    vi.advanceTimersByTime(999);
    expect(sockets).toHaveLength(1);
    vi.advanceTimersByTime(1);
    expect(sockets).toHaveLength(2);
  });

  it('a los 40 000 ms sin nada cierra, y a los 41 000 ms abre otra', () => {
    const { link, sockets, last } = setup();
    link.start();
    last().open();
    vi.advanceTimersByTime(40_000);
    expect(sockets[0]!.closed).toHaveLength(1);
    vi.advanceTimersByTime(1000);
    expect(sockets).toHaveLength(2);
  });

  it('reintenta a 1, 2, 5, 10 y 30 s (y 30 s después)', () => {
    const { link, sockets, last } = setup();
    link.start();
    for (const wait of [1000, 2000, 5000, 10_000, 30_000, 30_000, 30_000]) {
      const before = sockets.length;
      last().drop();
      vi.advanceTimersByTime(wait - 1);
      expect(sockets).toHaveLength(before);
      vi.advanceTimersByTime(1);
      expect(sockets).toHaveLength(before + 1);
    }
  });

  it('al abrir se reinician los reintentos', () => {
    const { link, sockets, last } = setup();
    link.start();
    last().drop();
    vi.advanceTimersByTime(1000);
    last().drop();
    vi.advanceTimersByTime(2000);
    last().open();
    last().drop();
    vi.advanceTimersByTime(1000);
    expect(sockets).toHaveLength(4);
  });

  it('con 4401 avisa y no reintenta', () => {
    const { link, sockets, last, onUnauthorized, statuses } = setup();
    link.start();
    last().open();
    last().drop(CLOSE.unauthorized);
    expect(onUnauthorized).toHaveBeenCalledTimes(1);
    vi.advanceTimersByTime(120_000);
    expect(sockets).toHaveLength(1);
    expect(onUnauthorized).toHaveBeenCalledTimes(1);
    expect(statuses.at(-1)).toBe('off');
  });

  it('con 4008 (demasiadas conexiones) espera 30 s', () => {
    const { link, sockets, last } = setup();
    link.start();
    last().open();
    last().drop(CLOSE.full);
    vi.advanceTimersByTime(29_999);
    expect(sockets).toHaveLength(1);
    vi.advanceTimersByTime(1);
    expect(sockets).toHaveLength(2);
  });

  it('con 4002 (sustituida o muerta) reconecta como cualquier otro cierre', () => {
    const { link, sockets, last } = setup();
    link.start();
    last().open();
    last().drop(CLOSE.dead);
    vi.advanceTimersByTime(1000);
    expect(sockets).toHaveLength(2);
  });

  it('al reconectar, el hello lleva el nombre de ahora', () => {
    let name = 'Chrome en Linux';
    const { link, sockets, last } = setup({ device: () => ({ ...device, name }) });
    link.start();
    last().open();
    last().drop();
    name = 'Sobremesa-PC';
    vi.advanceTimersByTime(1000);
    last().open();
    expect(sockets[0]!.sent[0]).toMatchObject({ type: 'hello', device: { name: 'Chrome en Linux' } });
    expect(sockets[1]!.sent[0]).toMatchObject({ type: 'hello', device: { name: 'Sobremesa-PC' } });
  });

  it('el hello tras reconectar lleva la misma conexión (conn)', () => {
    const { link, sockets, last } = setup();
    link.start();
    last().open();
    last().drop(CLOSE.dead);
    vi.advanceTimersByTime(1000);
    last().open();
    expect(sockets[0]!.sent[0]).toMatchObject({ type: 'hello', conn: 'conn-tab-1' });
    expect(sockets[1]!.sent[0]).toMatchObject({ type: 'hello', conn: 'conn-tab-1' });
  });

  it('stop cierra y no reintenta', () => {
    const { link, sockets, last, statuses } = setup();
    link.start();
    last().open();
    link.stop();
    expect(sockets[0]!.closed).toHaveLength(1);
    last().drop(1000); // el navegador avisa del cierre más tarde
    vi.advanceTimersByTime(120_000);
    expect(sockets).toHaveLength(1);
    expect(statuses.at(-1)).toBe('off');
    expect(link.send({ type: 'pong' })).toBe(false);
  });

  it('stop mientras espera para reintentar tampoco reintenta', () => {
    const { link, sockets, last } = setup();
    link.start();
    last().drop();
    link.stop();
    vi.advanceTimersByTime(120_000);
    expect(sockets).toHaveLength(1);
  });

  it('send sin conexión devuelve false', () => {
    const { link, last } = setup();
    expect(link.send({ type: 'rename', name: 'x' })).toBe(false);
    link.start();
    expect(link.send({ type: 'rename', name: 'x' })).toBe(false); // conectando
    last().open();
    expect(link.send({ type: 'rename', name: 'x' })).toBe(true);
    expect(last().sent.at(-1)).toEqual({ type: 'rename', name: 'x' });
    last().drop();
    expect(link.send({ type: 'rename', name: 'y' })).toBe(false);
    vi.advanceTimersByTime(1000);
    last().open();
    expect(last().sent).toEqual([{ type: 'hello', device, conn: 'conn-tab-1' }]); // no se encoló nada
  });

  it('un mensaje que no es JSON se ignora', () => {
    const { link, last, messages } = setup();
    link.start();
    last().open();
    last().onmessage?.({ data: 'no-json' });
    expect(messages).toEqual([]);
  });
});

describe('la dirección del canal', () => {
  it('wss con https y ws con http', () => {
    expect(socketUrl({ protocol: 'https:', host: 'musica.example' })).toBe(`wss://musica.example${DEVICES_PATH}`);
    expect(socketUrl({ protocol: 'http:', host: 'localhost:5173' })).toBe(`ws://localhost:5173${DEVICES_PATH}`);
  });
});
