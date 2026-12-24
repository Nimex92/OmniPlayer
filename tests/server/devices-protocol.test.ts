import { readFileSync } from 'node:fs';
import { describe, expect, it } from 'vitest';
import { parseClientMessage } from '../../server/devices/protocol.ts';

const examples = JSON.parse(readFileSync(new URL('../../api/devices-examples.json', import.meta.url), 'utf8')) as {
  client: Record<string, Record<string, unknown>>;
  server: Record<string, Record<string, unknown>>;
};
const parse = (x: unknown) => parseClientMessage(JSON.stringify(x));
const device = { id: '3f1c2a9e-0000-4000-8000-000000000001', name: 'Chrome en Linux', kind: 'computer' };
const state = (over: Record<string, unknown> = {}) => ({
  type: 'state',
  state: { trackIds: ['a', 'b'], order: [0, 1], index: 0, positionMs: 0, playing: true, shuffle: false, repeat: 'off', volume: 1, ...over },
});
const command = (c: Record<string, unknown>) => ({ type: 'command', command: c });

describe('parseClientMessage', () => {
  it('acepta cada ejemplo del cliente tal cual', () => {
    expect(Object.keys(examples.client).toSorted()).toEqual(['command_playQueue', 'command_seek', 'hello', 'pong', 'progress', 'rename', 'state', 'transfer']);
    for (const [name, x] of Object.entries(examples.client)) expect(parse(x), name).toEqual(x);
  });

  it('los ejemplos del servidor son los acordados', () => {
    expect(Object.keys(examples.server).toSorted()).toEqual(['command_next', 'command_playQueue', 'devices', 'ended', 'error', 'ping', 'state', 'takeover']);
  });

  it('rechaza lo que no cuadra', () => {
    expect(parseClientMessage('{')).toBeNull();
    expect(parseClientMessage('null')).toBeNull();
    expect(parseClientMessage('[]')).toBeNull();
    expect(parse({ type: 'nada' })).toBeNull();
    expect(parse({ type: 'hello', device: { ...device, id: 'x' } })).toBeNull();
    expect(parse({ type: 'hello', device: { ...device, name: 'x'.repeat(61) } })).toBeNull();
    expect(parse({ type: 'hello', device: { ...device, kind: 'tv' } })).toBeNull();
    expect(parse({ type: 'hello', device, conn: 'x' })).toBeNull();
    expect(parse(state({ trackIds: Array.from({ length: 1001 }, (_, i) => `t${i}`), order: Array.from({ length: 1001 }, (_, i) => i) }))).toBeNull();
    expect(parse(state({ trackIds: ['a'.repeat(65), 'b'] }))).toBeNull();
    expect(parse(state({ order: [0, 0] }))).toBeNull();
    expect(parse(state({ index: 5 }))).toBeNull();
    expect(parse(state({ volume: 1.5 }))).toBeNull();
    expect(parse(state({ positionMs: 24 * 3_600_000 + 1 }))).toBeNull();
    expect(parse(state({ repeat: 'loop' }))).toBeNull();
    expect(parse(command({ kind: 'seek', positionMs: -1 }))).toBeNull();
    expect(parse(command({ kind: 'playQueue', trackIds: [], index: 0, shuffle: false }))).toBeNull();
    expect(parse(command({ kind: 'playQueue', trackIds: ['a'], index: 1, shuffle: false }))).toBeNull();
    expect(parse(command({ kind: 'repeat', mode: 'loop' }))).toBeNull();
    expect(parse(command({ kind: 'volume', value: 2 }))).toBeNull();
    expect(parse(command({ kind: 'bailar' }))).toBeNull();
    expect(parse({ type: 'transfer', to: 'x' })).toBeNull();
    expect(parse({ type: 'rename', name: '   ' })).toBeNull();
    expect(parse({ type: 'rename', name: 'x'.repeat(61) })).toBeNull();
    expect(parse({ type: 'progress', positionMs: 1000 })).toBeNull();
  });

  it('recorta el nombre y deja fuera lo que sobra', () => {
    expect(parse({ type: 'hello', device: { ...device, name: '  Chrome en Linux ' } })).toEqual({ type: 'hello', device });
    expect(parse({ type: 'rename', name: ' Sobremesa-PC  ' })).toEqual({ type: 'rename', name: 'Sobremesa-PC' });
    expect(parse({ type: 'pong', extra: 1 })).toEqual({ type: 'pong' });
    expect(parse(command({ kind: 'play', extra: 1 }))).toEqual(command({ kind: 'play' }));
  });
});
