import { WebSocketServer } from 'ws';
import { MAX_MESSAGE_BYTES } from '../../src/api/devices.ts';

/** El `WebSocketServer` que `serve()` usa para las subidas a WebSocket; lo que pase de `MAX_MESSAGE_BYTES` se cierra con 1009. */
export function makeWss(): WebSocketServer {
  return new WebSocketServer({ noServer: true, maxPayload: MAX_MESSAGE_BYTES });
}
