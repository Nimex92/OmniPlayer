/**
 * Fase 7: protocolo de dispositivos y mando a distancia (WebSocket `DEVICES_PATH`).
 * Lo comparten el servidor, la web y la app de Android; `api/devices-examples.json` trae un ejemplo de cada mensaje.
 */
import type { Playback, Repeat, Track } from './types.ts';

export type DeviceKind = 'computer' | 'phone';
export interface DeviceInfo { id: string; name: string; kind: DeviceKind }
/** Lo que publica el que suena. `trackIds` ≤ 1000, `order` es una permutación de sus índices. */
export interface DeviceState { trackIds: string[]; order: number[]; index: number; positionMs: number; playing: boolean; shuffle: boolean; repeat: Repeat; volume: number }
export type Command =
  | { kind: 'play' } | { kind: 'pause' } | { kind: 'next' } | { kind: 'prev' }
  | { kind: 'seek'; positionMs: number }
  | { kind: 'playQueue'; trackIds: string[]; index: number; shuffle: boolean }
  | { kind: 'shuffle'; on: boolean } | { kind: 'repeat'; mode: Repeat } | { kind: 'volume'; value: number };
/** Como `Command`, pero `playQueue` llega con las canciones ya resueltas por el servidor. */
export type DeliveredCommand = Exclude<Command, { kind: 'playQueue' }> | { kind: 'playQueue'; tracks: Track[]; index: number; shuffle: boolean };
/** Lo que ven los mandos: la canción resuelta, no la cola entera. */
export interface RemoteState { track: Track | null; index: number; length: number; positionMs: number; playing: boolean; shuffle: boolean; repeat: Repeat; volume: number }

export type ClientMessage =
  // el primero, en ≤ 10 s; `conn`: id de esta conexión (por pestaña o por instalación), para que una reconexión sustituya a la vieja
  | { type: 'hello'; device: DeviceInfo; conn?: string }
  | { type: 'state'; state: DeviceState }          // al cambiar algo
  | { type: 'progress'; positionMs: number; playing: boolean } // cada 5 s sonando (solo el activo)
  | { type: 'command'; command: Command }
  | { type: 'transfer'; to: string }
  | { type: 'rename'; name: string }               // nombre nuevo de este dispositivo (1–60)
  | { type: 'pong' };
export type ServerMessage =
  // orden de llegada; `here`: esta conexión es la que suena en el activo (distinto para cada destinatario)
  | { type: 'devices'; devices: DeviceInfo[]; activeId: string | null; here: boolean }
  | { type: 'state'; deviceId: string; state: RemoteState }            // a todos menos al que suena
  | { type: 'command'; command: DeliveredCommand }                     // solo al activo
  | { type: 'takeover'; playback: Playback | null; play: boolean }     // al que recibe la música
  | { type: 'ended'; playback: Playback | null }                       // el activo se ha ido; en pausa
  | { type: 'ping' }
  | { type: 'error'; message: string };

export const DEVICES_PATH = '/api/v1/devices/socket';
export const HELLO_TIMEOUT_MS = 10_000;
export const PING_EVERY_MS = 15_000;     // el servidor manda `ping`; el cliente responde `pong`
export const DEAD_AFTER_MS = 40_000;     // sin ningún mensaje en 40 s: fuera (servidor) / reconectar (cliente)
export const PROGRESS_EVERY_MS = 5_000;
export const MAX_CONNECTIONS_PER_USER = 20; // conexiones (pestañas incluidas), no dispositivos
export const MAX_MESSAGE_BYTES = 256 * 1024;
export const RATE_LIMIT = { messages: 100, perMs: 10_000 };
export const CLOSE = { protocol: 4001, dead: 4002, full: 4008, unauthorized: 4401, tooMany: 4429 } as const;
export const RECONNECT_MS = [1000, 2000, 5000, 10_000, 30_000]; // y 30 s a partir de ahí
