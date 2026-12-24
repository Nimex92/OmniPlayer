// @vitest-environment jsdom
import { afterEach, beforeAll, beforeEach, describe, expect, it, vi } from 'vitest';
import { act, createElement } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import type { ClientMessage, Command, DeviceInfo, RemoteState, ServerMessage } from '../../src/api/devices.ts';
import type { Playback, Track } from '../../src/api/types.ts';
import { setCommandSender, usePlayer } from '../../src/player/store.ts';
import { handleServerMessage, useDevices } from '../../src/player/devices.ts';
import { useResume } from '../../src/player/resume.ts';

const session = vi.hoisted(() => ({ user: { id: 'u1', name: 'Nimex' } }));
vi.mock('../../src/auth/useSession.ts', () => ({ useSession: () => ({ user: session.user, loading: false, logout: async () => {} }) }));

const track = (id: string): Track => ({ id, title: id, artist: 'A', album: 'B', albumId: 'b', artistId: 'a', trackNo: null, discNo: null, durationMs: 200_000, codec: null, bitrate: null, hasCover: false, hasVideo: false, videoSync: null });
const tres = [track('t1'), track('t2'), track('t3')];
const otro: DeviceInfo = { id: 'otro-movil', name: 'Xiaomi 14T', kind: 'phone' };

const remoteState = (over: Partial<RemoteState> = {}): RemoteState => ({ track: track('r1'), index: 0, length: 5, positionMs: 42_000, playing: true, shuffle: false, repeat: 'off', volume: 0.8, ...over });
const playback = (over: Partial<Playback> = {}): Playback => ({ tracks: tres, order: [0, 1, 2], index: 1, positionMs: 61_000, shuffle: false, repeat: 'off', device: 'Xiaomi 14T', updatedAt: 1, ...over });

let sent: ClientMessage[];
let send: (m: ClientMessage) => boolean;
let commands: Command[];
const selfId = () => useDevices.getState().selfId;
const self = (): DeviceInfo => ({ id: selfId(), name: 'Chrome en Linux', kind: 'computer' });
const receive = (msg: ServerMessage) => handleServerMessage(msg, send);
/** Esta pestaña es la que suena (o la que ejecuta). */
const beActive = () => receive({ type: 'devices', devices: [self(), otro], activeId: selfId(), here: true });
/** Suena el móvil y esta pestaña hace de mando. */
const beRemote = () => receive({ type: 'devices', devices: [self(), otro], activeId: otro.id, here: false });
const audioEl = () => document.querySelector<HTMLAudioElement>('#omniplayer-audio');
const statesSent = () => sent.filter((m): m is Extract<ClientMessage, { type: 'state' }> => m.type === 'state');

beforeAll(() => {
  (globalThis as { IS_REACT_ACT_ENVIRONMENT?: boolean }).IS_REACT_ACT_ENVIRONMENT = true;
});

beforeEach(() => {
  vi.useFakeTimers();
  HTMLMediaElement.prototype.play = vi.fn(() => Promise.reject(new DOMException('', 'NotAllowedError')));
  HTMLMediaElement.prototype.pause = vi.fn();
  vi.stubGlobal('fetch', vi.fn(async () => new Response(JSON.stringify({ playback: null }), { headers: { 'content-type': 'application/json' } })));
  sent = [];
  send = (m) => (sent.push(m), true);
  commands = [];
  setCommandSender((c) => commands.push(c));
  // Nadie suena: cada prueba empieza sin mando y con el reproductor vacío.
  receive({ type: 'devices', devices: [self()], activeId: null, here: false });
  usePlayer.getState().clear();
  sent = [];
  vi.clearAllMocks();
});

afterEach(() => {
  setCommandSender(null);
  vi.unstubAllGlobals();
  vi.useRealTimers();
});

describe('el reproductor sabe si suena aquí o en otro dispositivo', () => {
  it('en modo mando, cada control manda su orden y no toca el audio', () => {
    localStorage.setItem('op.volume', '0.3');
    const p = usePlayer.getState();
    p.enterRemote({ deviceId: otro.id, name: otro.name, otherTab: false });
    p.applyRemote(remoteState({ playing: true, shuffle: false, repeat: 'off' }));
    vi.clearAllMocks();

    const s = () => usePlayer.getState();
    s().playList(tres, 2);
    s().toggle();
    s().next();
    s().prev();
    s().seek(30_000);
    s().toggleShuffle();
    s().cycleRepeat();
    s().setVolume(0.5);

    expect(commands).toEqual([
      { kind: 'playQueue', trackIds: ['t1', 't2', 't3'], index: 2, shuffle: false },
      { kind: 'pause' },
      { kind: 'next' },
      { kind: 'prev' },
      { kind: 'seek', positionMs: 30000 },
      { kind: 'shuffle', on: true },
      { kind: 'repeat', mode: 'all' },
      { kind: 'volume', value: 0.5 },
    ]);
    expect(HTMLMediaElement.prototype.play).not.toHaveBeenCalled();
    expect(localStorage.getItem('op.volume')).toBe('0.3');
    expect(s().current?.id).toBe('r1');
  });

  it('silenciar en modo mando manda volumen 0 y luego el último', () => {
    const p = usePlayer.getState();
    p.enterRemote({ deviceId: otro.id, name: otro.name, otherTab: false });
    p.applyRemote(remoteState({ volume: 0.6 }));
    usePlayer.getState().toggleMute();
    usePlayer.getState().applyRemote(remoteState({ volume: 0 }));
    usePlayer.getState().toggleMute();
    expect(commands).toEqual([{ kind: 'volume', value: 0 }, { kind: 'volume', value: 0.6 }]);
  });

  it('al dejar de ser mando vuelve al volumen guardado', () => {
    localStorage.setItem('op.volume', '0.3');
    beRemote();
    receive({ type: 'state', deviceId: otro.id, state: remoteState({ volume: 0.9 }) });
    expect(usePlayer.getState().volume).toBe(0.9);
    receive({ type: 'devices', devices: [self()], activeId: null, here: false });
    expect(usePlayer.getState().remote).toBeNull();
    expect(usePlayer.getState().volume).toBe(0.3);
  });

  it('si otro pasa a ser el activo mientras aquí suena, aquí se calla', () => {
    beActive();
    usePlayer.getState().playList(tres, 0);
    usePlayer.getState().patch({ isPlaying: true });
    expect(audioEl()?.getAttribute('src')).toBeTruthy();

    beRemote();

    const s = usePlayer.getState();
    expect(s.remote).toEqual({ deviceId: otro.id, name: 'Xiaomi 14T', otherTab: false });
    expect(s.isPlaying).toBe(false);
    expect(HTMLMediaElement.prototype.pause).toHaveBeenCalled();
    expect(audioEl()?.hasAttribute('src')).toBe(false);
  });

  it('si otra pestaña de este equipo empieza a sonar, esta se calla', () => {
    beActive();
    usePlayer.getState().playList(tres, 0);
    usePlayer.getState().patch({ isPlaying: true });

    receive({ type: 'devices', devices: [self(), otro], activeId: selfId(), here: false });
    expect(usePlayer.getState().remote).toMatchObject({ deviceId: selfId(), otherTab: true });
    expect(HTMLMediaElement.prototype.pause).toHaveBeenCalled();

    receive({ type: 'devices', devices: [self(), otro], activeId: selfId(), here: true });
    expect(usePlayer.getState().remote).toBeNull();
  });

  it('cambiar el nombre', () => {
    beActive();
    sent = [];
    expect(useDevices.getState().rename('  Sobremesa-PC ')).toBe(true);
    expect(localStorage.getItem('op.deviceName')).toBe('Sobremesa-PC');
    expect(sent).toEqual([{ type: 'rename', name: 'Sobremesa-PC' }]);

    sent = [];
    expect(useDevices.getState().rename('')).toBe(false);
    expect(sent).toEqual([]);
  });

  it('pasar la música a otro dispositivo', () => {
    beActive();
    sent = [];
    useDevices.getState().transfer(otro.id);
    expect(sent).toEqual([{ type: 'transfer', to: otro.id }]);
  });

  it('el estado del que suena se ve aquí', () => {
    beRemote();
    receive({ type: 'state', deviceId: otro.id, state: remoteState({ positionMs: 42_000, playing: true }) });
    const s = usePlayer.getState();
    expect(s.current?.id).toBe('r1');
    expect(s.isPlaying).toBe(true);
    expect(s.positionMs).toBe(42_000);
    expect(s.queue?.tracks.map((t) => t.id)).toEqual(['r1']);

    // Mientras suena allí, la barra avanza sola aquí.
    vi.advanceTimersByTime(2000);
    expect(usePlayer.getState().positionMs).toBeGreaterThanOrEqual(43_500);
  });

  it('si el que suena se va, queda lo último en pausa', () => {
    beRemote();
    receive({ type: 'state', deviceId: otro.id, state: remoteState() });
    receive({ type: 'devices', devices: [self()], activeId: null, here: false });
    receive({ type: 'ended', playback: playback({ index: 1, positionMs: 61_000 }) });

    const s = usePlayer.getState();
    expect(s.remote).toBeNull();
    expect(s.current?.id).toBe('t2');
    expect(s.isPlaying).toBe(false);
    expect(s.positionMs).toBe(61_000);
    expect(HTMLMediaElement.prototype.play).not.toHaveBeenCalled();
  });

  it('lo que queda tras irse el que suena no pisa lo guardado en /me/playback', async () => {
    const root: Root = createRoot(document.createElement('div'));
    const Resume = () => {
      useResume();
      return null;
    };
    await act(async () => root.render(createElement(Resume)));
    beRemote();
    receive({ type: 'state', deviceId: otro.id, state: remoteState() });
    receive({ type: 'devices', devices: [self()], activeId: null, here: false });
    receive({ type: 'ended', playback: playback() });
    await act(async () => {
      await vi.advanceTimersByTimeAsync(20_000);
      document.dispatchEvent(new Event('visibilitychange'));
      window.dispatchEvent(new Event('pagehide'));
    });
    const puts = vi.mocked(fetch).mock.calls.filter(([url, init]) => String(url).includes('/me/playback') && init?.method === 'PUT');
    expect(puts).toEqual([]);
    expect(usePlayer.getState().current?.id).toBe('t2');
    await act(async () => root.unmount());
  });

  it('al recibir la música carga la cola y la publica', async () => {
    beRemote();
    receive({ type: 'devices', devices: [self(), otro], activeId: selfId(), here: true });
    receive({ type: 'takeover', playback: playback({ index: 2, positionMs: 5000 }), play: true });
    await vi.advanceTimersByTimeAsync(400);

    const s = usePlayer.getState();
    expect(s.remote).toBeNull();
    expect(s.current?.id).toBe('t3');
    expect(HTMLMediaElement.prototype.play).toHaveBeenCalled();
    expect(statesSent().at(-1)?.state).toMatchObject({ trackIds: ['t1', 't2', 't3'], index: 2, positionMs: 5000 });
  });

  it('si el navegador no deja sonar, se publica en pausa', async () => {
    beActive();
    receive({ type: 'command', command: { kind: 'playQueue', tracks: tres, index: 1, shuffle: false } });
    await vi.advanceTimersByTimeAsync(400);

    expect(HTMLMediaElement.prototype.play).toHaveBeenCalled();
    expect(usePlayer.getState().isPlaying).toBe(false);
    expect(usePlayer.getState().current?.id).toBe('t2');
    const last = statesSent().at(-1);
    expect(last?.state).toMatchObject({ trackIds: ['t1', 't2', 't3'], index: 1, playing: false });
  });

  it('un cambio de canción se publica al momento: el traspaso que llega justo después parte de ahí', () => {
    beActive();
    usePlayer.getState().playList(tres, 0);
    sent = [];
    // Un mando pone otra cola y, sin esperar nada, se pasa la música a otro dispositivo.
    receive({ type: 'command', command: { kind: 'playQueue', tracks: [track('n1')], index: 0, shuffle: false } });
    expect(statesSent().at(-1)?.state).toMatchObject({ trackIds: ['n1'], index: 0 });
    beRemote();
    expect(statesSent().at(-1)?.state).toMatchObject({ trackIds: ['n1'] });
  });

  it('un cambio de canción justo antes de un ended también ya se ha publicado', () => {
    beActive();
    usePlayer.getState().playList(tres, 0);
    sent = [];
    usePlayer.getState().next();
    expect(statesSent().at(-1)?.state).toMatchObject({ trackIds: ['t1', 't2', 't3'], index: 1 });
  });

  it('sonar y pausar enseguida publica primero que suena (y así pasa a ser el activo)', () => {
    receive({ type: 'devices', devices: [self(), otro], activeId: null, here: false });
    usePlayer.getState().playList(tres, 0);
    sent = [];
    usePlayer.getState().patch({ isPlaying: true });
    usePlayer.getState().patch({ isPlaying: false });
    expect(statesSent().map((m) => m.state.playing)).toEqual([true]);
  });

  it('al pasar a mando no sale nada pendiente: un «sonando» tardío volvería a reclamar ser el activo', () => {
    beActive();
    usePlayer.getState().playList(tres, 0);
    usePlayer.getState().patch({ isPlaying: true });
    sent = [];
    usePlayer.getState().setVolume(0.4);
    expect(statesSent()).toEqual([]);
    beRemote();
    vi.advanceTimersByTime(1000);
    expect(statesSent()).toEqual([]);
  });

  it('si vuelve a ser el activo sin traspaso, pone lo que tenía en pausa y lo publica en pausa', () => {
    beActive();
    usePlayer.getState().playList(tres, 1);
    usePlayer.getState().patch({ isPlaying: true, positionMs: 30_000 });
    beRemote();
    sent = [];
    // El servidor recibió tarde su «sonando» y la vuelve a hacer activa; no llega ningún takeover.
    receive({ type: 'devices', devices: [self(), otro], activeId: selfId(), here: true });
    vi.advanceTimersByTime(1500);

    const s = usePlayer.getState();
    expect(s.remote).toBeNull();
    expect(s.current?.id).toBe('t2');
    expect(s.isPlaying).toBe(false);
    expect(statesSent().at(-1)?.state).toMatchObject({ trackIds: ['t1', 't2', 't3'], index: 1, playing: false });
    expect(statesSent().some((m) => m.state.playing)).toBe(false);
  });

  it('si llega el takeover, manda lo que trae y no lo que tenía antes', async () => {
    beActive();
    usePlayer.getState().playList([track('v1'), track('v2')], 0);
    usePlayer.getState().patch({ isPlaying: true });
    beRemote();
    receive({ type: 'devices', devices: [self(), otro], activeId: selfId(), here: true });
    receive({ type: 'takeover', playback: playback({ index: 2, positionMs: 5000 }), play: false });
    await vi.advanceTimersByTimeAsync(2000);
    expect(usePlayer.getState().current?.id).toBe('t3');
    expect(statesSent().at(-1)?.state).toMatchObject({ trackIds: ['t1', 't2', 't3'], index: 2 });
  });

  it('tras reconectar sin activo, la pestaña que suena lo publica enseguida y vuelve a ser el activo', () => {
    usePlayer.getState().playList(tres, 0);
    usePlayer.getState().patch({ isPlaying: true });
    sent = [];
    receive({ type: 'devices', devices: [self(), otro], activeId: null, here: false });
    expect(statesSent()).toHaveLength(1);
    expect(statesSent()[0]?.state).toMatchObject({ trackIds: ['t1', 't2', 't3'], playing: true });
  });

  it('tras reconectar sin activo, una pestaña en pausa o de mando no reclama nada', () => {
    usePlayer.getState().playList(tres, 0);
    sent = [];
    receive({ type: 'devices', devices: [self(), otro], activeId: null, here: false });
    expect(statesSent()).toEqual([]);

    beRemote();
    receive({ type: 'state', deviceId: otro.id, state: remoteState({ playing: true }) });
    sent = [];
    receive({ type: 'devices', devices: [self(), otro], activeId: null, here: false });
    expect(statesSent()).toEqual([]);
  });

  it('arrastrar la barra o el volumen en modo mando manda pocas órdenes y no salta atrás', () => {
    const p = usePlayer.getState();
    p.enterRemote({ deviceId: otro.id, name: otro.name, otherTab: false });
    p.applyRemote(remoteState({ positionMs: 10_000, playing: true, volume: 0.8 }));
    // Arrastre de 2 s: un paso cada 10 ms (200 pasos), como un deslizador de verdad.
    for (let i = 1; i <= 200; i++) {
      usePlayer.getState().seek(10_000 + i * 500);
      vi.advanceTimersByTime(10);
    }
    for (let i = 1; i <= 200; i++) {
      usePlayer.getState().setVolume(0.8 - i * 0.004);
      vi.advanceTimersByTime(10);
    }
    vi.advanceTimersByTime(1000);
    const seeks = commands.filter((c) => c.kind === 'seek');
    const volumes = commands.filter((c) => c.kind === 'volume');
    expect(seeks.length).toBeLessThanOrEqual(10);
    expect(volumes.length).toBeLessThanOrEqual(10);
    expect(seeks.at(-1)).toEqual({ kind: 'seek', positionMs: 110_000 });
    expect(volumes.at(-1)?.kind === 'volume' && volumes.at(-1)?.value).toBeCloseTo(0, 5);
    // Lo que se ve es lo que se ha puesto, no lo que decía el que suena antes de recibir la orden.
    expect(usePlayer.getState().volume).toBeCloseTo(0, 5);
    expect(usePlayer.getState().positionMs).toBeGreaterThanOrEqual(110_000);
  });

  it('un estado viejo que llega justo después de arrastrar no devuelve la barra atrás', () => {
    beRemote();
    receive({ type: 'state', deviceId: otro.id, state: remoteState({ positionMs: 10_000, playing: false, volume: 0.8 }) });
    usePlayer.getState().seek(90_000);
    usePlayer.getState().setVolume(0.2);
    receive({ type: 'state', deviceId: otro.id, state: remoteState({ positionMs: 10_000, playing: false, volume: 0.8 }) });
    vi.advanceTimersByTime(600);
    expect(usePlayer.getState().positionMs).toBe(90_000);
    expect(usePlayer.getState().volume).toBe(0.2);
    // Pasado un rato, manda otra vez lo que diga el que suena.
    vi.advanceTimersByTime(3000);
    receive({ type: 'state', deviceId: otro.id, state: remoteState({ positionMs: 95_000, playing: false, volume: 0.3 }) });
    expect(usePlayer.getState().positionMs).toBe(95_000);
    expect(usePlayer.getState().volume).toBe(0.3);
  });

  it('una orden next siendo el activo pasa de canción', () => {
    beActive();
    usePlayer.getState().playList(tres, 0);
    receive({ type: 'command', command: { kind: 'next' } });
    expect(usePlayer.getState().current?.id).toBe('t2');
  });

  it('las órdenes de aleatorio, repetición y volumen se aplican aquí si es el activo', () => {
    beActive();
    usePlayer.getState().playList(tres, 0);
    receive({ type: 'command', command: { kind: 'shuffle', on: true } });
    receive({ type: 'command', command: { kind: 'shuffle', on: true } });
    receive({ type: 'command', command: { kind: 'repeat', mode: 'one' } });
    receive({ type: 'command', command: { kind: 'volume', value: 0.4 } });
    const s = usePlayer.getState();
    expect(s.queue?.shuffle).toBe(true);
    expect(s.queue?.repeat).toBe('one');
    expect(s.volume).toBe(0.4);
  });

  it('una orden no se ejecuta en una pestaña que hace de mando', () => {
    beRemote();
    receive({ type: 'state', deviceId: otro.id, state: remoteState() });
    receive({ type: 'command', command: { kind: 'playQueue', tracks: tres, index: 0, shuffle: false } });
    expect(usePlayer.getState().current?.id).toBe('r1');
    expect(HTMLMediaElement.prototype.play).not.toHaveBeenCalled();
  });

  it('mientras suena y es el activo, manda la posición cada 5 s', async () => {
    beActive();
    usePlayer.getState().playList(tres, 0);
    await vi.advanceTimersByTimeAsync(0); // el navegador rechaza el play() de la carga…
    usePlayer.getState().patch({ isPlaying: true, positionMs: 12_345 }); // …y luego suena (como tras un clic)
    sent = [];
    await vi.advanceTimersByTimeAsync(5000);
    expect(sent).toContainEqual({ type: 'progress', positionMs: 12_345, playing: true });
  });
});
