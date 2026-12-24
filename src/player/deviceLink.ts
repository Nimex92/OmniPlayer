// oxlint-disable unicorn/prefer-add-event-listener -- `SocketLike` (el contrato con Task 4 y las pruebas) usa on*, y cada socket tiene un solo dueño
import { CLOSE, DEAD_AFTER_MS, DEVICES_PATH, RECONNECT_MS, type ClientMessage, type DeviceInfo, type ServerMessage } from '../api/devices.ts';

/** Lo que usamos de `WebSocket` (las pruebas meten uno falso). */
export interface SocketLike {
  send(data: string): void;
  close(code?: number): void;
  onopen: (() => void) | null;
  onmessage: ((e: { data: string }) => void) | null;
  onclose: ((e: { code: number }) => void) | null;
}

export type LinkStatus = 'off' | 'connecting' | 'open';

export interface DeviceLinkOptions {
  url: string;
  /** Id de esta conexión (por pestaña, `connId()`): va en cada `hello`, también al reconectar. */
  conn: string;
  /** Se vuelve a leer en cada hello (el nombre puede haber cambiado). */
  device: () => DeviceInfo;
  /** `ping` no llega aquí: lo contesta el propio link. */
  onMessage: (msg: ServerMessage) => void;
  onStatus: (s: LinkStatus) => void;
  /** Cierre 4401: no reconecta. */
  onUnauthorized: () => void;
  /** Por defecto `new WebSocket(url)`. */
  open?: (url: string) => SocketLike;
}

const FULL_WAIT_MS = 30_000;

export const socketUrl = (loc: { protocol: string; host: string }): string =>
  `${loc.protocol === 'https:' ? 'wss:' : 'ws:'}//${loc.host}${DEVICES_PATH}`;

/**
 * Conexión de la web con el canal de dispositivos: manda `hello` al abrir, contesta los `ping`,
 * y reconecta (1, 2, 5, 10 y 30 s) si se corta o pasan 40 s sin oír nada. Con 4401 se rinde.
 */
export class DeviceLink {
  private readonly o: DeviceLinkOptions;
  private socket: SocketLike | null = null;
  private isOpen = false;
  private running = false;
  private attempt = 0;
  private retryTimer: ReturnType<typeof setTimeout> | null = null;
  private deadTimer: ReturnType<typeof setTimeout> | null = null;
  private status: LinkStatus = 'off';

  constructor(o: DeviceLinkOptions) {
    this.o = o;
  }

  start(): void {
    if (this.running) return;
    this.running = true;
    this.attempt = 0;
    this.connect();
  }

  stop(): void {
    this.running = false;
    this.clearTimers();
    this.drop();
    this.setStatus('off');
  }

  /** Manda si hay conexión abierta; si no, devuelve false y no lo guarda para luego. */
  send(msg: ClientMessage): boolean {
    if (!this.socket || !this.isOpen) return false;
    try {
      this.socket.send(JSON.stringify(msg));
      return true;
    } catch {
      return false;
    }
  }

  private connect(): void {
    this.retryTimer = null;
    this.setStatus('connecting');
    let socket: SocketLike;
    try {
      socket = (this.o.open ?? ((url) => new WebSocket(url) as unknown as SocketLike))(this.o.url);
    } catch {
      this.retry(this.nextDelay());
      return;
    }
    this.socket = socket;
    socket.onopen = () => {
      this.isOpen = true;
      this.attempt = 0;
      this.setStatus('open');
      this.send({ type: 'hello', device: this.o.device(), conn: this.o.conn });
      this.armDead();
    };
    socket.onmessage = (e) => {
      this.armDead();
      let msg: ServerMessage;
      try {
        msg = JSON.parse(e.data) as ServerMessage;
      } catch {
        return;
      }
      if (msg?.type === 'ping') this.send({ type: 'pong' });
      else if (msg && typeof msg.type === 'string') this.o.onMessage(msg);
    };
    socket.onclose = (e) => {
      this.detach();
      if (e.code === CLOSE.unauthorized) {
        this.running = false;
        this.setStatus('off');
        this.o.onUnauthorized();
        return;
      }
      this.retry(e.code === CLOSE.full ? FULL_WAIT_MS : this.nextDelay());
    };
  }

  /** 40 s sin ningún mensaje: la conexión está muerta aunque el navegador no lo sepa. */
  private armDead(): void {
    if (this.deadTimer) clearTimeout(this.deadTimer);
    this.deadTimer = setTimeout(() => {
      this.deadTimer = null;
      this.drop();
      this.retry(this.nextDelay());
    }, DEAD_AFTER_MS);
  }

  private nextDelay(): number {
    const ms = RECONNECT_MS[Math.min(this.attempt, RECONNECT_MS.length - 1)]!;
    this.attempt++;
    return ms;
  }

  private retry(ms: number): void {
    if (!this.running) return;
    this.setStatus('connecting');
    this.retryTimer = setTimeout(() => this.connect(), ms);
  }

  /** Cierra el socket actual sin escuchar su `onclose` (que el navegador manda más tarde). */
  private drop(): void {
    const s = this.socket;
    this.detach();
    if (!s) return;
    try {
      s.close(1000);
    } catch {
      // ya estaba cerrado
    }
  }

  private detach(): void {
    if (this.deadTimer) clearTimeout(this.deadTimer);
    this.deadTimer = null;
    const s = this.socket;
    if (s) s.onopen = s.onmessage = s.onclose = null;
    this.socket = null;
    this.isOpen = false;
  }

  private clearTimers(): void {
    if (this.retryTimer) clearTimeout(this.retryTimer);
    if (this.deadTimer) clearTimeout(this.deadTimer);
    this.retryTimer = this.deadTimer = null;
  }

  private setStatus(s: LinkStatus): void {
    if (s === this.status) return;
    this.status = s;
    this.o.onStatus(s);
  }
}
