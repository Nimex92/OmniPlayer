# Fase 7: dispositivos y mando a distancia — plan de construcción

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Un solo dispositivo (un equipo, no una pestaña) suena por cuenta y los demás hacen de mando a distancia (reproducir, pausar, siguiente, anterior, saltar, poner otra cola, aleatorio, repetición, volumen), con un selector «Dispositivos» para pasar la música de uno a otro y cambiar el nombre del propio, en la web y en la app de Android (también en Android Auto, por la `MediaSession` de siempre).

**Architecture:** El servidor abre un WebSocket autenticado (`GET /api/v1/devices/socket`, cookie o `Bearer`) con el `upgradeWebSocket` que ya trae `@hono/node-server` 2 y un `WebSocketServer` de `ws`. Un registro en memoria (`server/devices/hub.ts`) guarda, por cuenta, los dispositivos conectados (cada uno con el conjunto de sus conexiones: las pestañas de un navegador comparten id), cuál está activo, qué conexión suena y su último estado; reparte estados y órdenes solo dentro de la cuenta y no reproduce ni escribe nada en la base de datos. La conexión que suena publica su estado; la que empieza a sonar se vuelve la activa y cualquier otra que estuviera sonando (de otro equipo o del mismo) se pausa al ver que no es ella. Web (zustand) y Android (OkHttp) hablan el mismo protocolo JSON, fijado en `src/api/devices.ts` y en los ejemplos de `api/devices-examples.json`, que prueban los tres lados.

**Tech Stack:** Servidor Hono 5 + `@hono/node-server` 2 + `ws` 8 + `node:sqlite`, vitest. Web React 19 + zustand + Tailwind 4, Playwright. Android Kotlin 2.1, Compose + Material 3, Media3 1.5, OkHttp 4.12 (WebSocket) + kotlinx.serialization, DataStore; pruebas JUnit 4, Robolectric, MockWebServer.

**Spec:** `docs/superpowers/specs/2026-12-24-fase7-dispositivos-design.md`

## Global Constraints

- Rama `fase-1-web`; nada de cambiar de rama, stash ni reset. Cada commit añade solo los archivos de su tarea (`git add <rutas>`), mensaje en español como el `git log` y con la línea final `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.
- Toda la interfaz en español, en minúscula salvo la primera letra («Dispositivos», «Este dispositivo», «Cambiar nombre», «Escuchando en Chrome en Linux», «Suena en otra pestaña»).
- Un dispositivo es un equipo, no una pestaña: todas las pestañas de un navegador comparten id y salen como una sola fila; cambiar de pestaña no cambia de dispositivo.
- OmniPlayer mantiene su violeta (`bg-brand` / `OmniGradient`, lila `#c4a5ff`, violeta `#8b5cf6` → orquídea `#d946ef`). Nada verde ni marca de Spotify.
- Nunca se tocan los archivos de música ni sus etiquetas.
- Una cuenta nunca ve ni controla dispositivos de otra: el registro va por `userId` y ningún mensaje sale de la cuenta que lo manda.
- Esta función nunca hace que suenen dos dispositivos (ni dos pestañas) de la misma cuenta a la vez: la conexión que está sonando y recibe un `devices` en el que no es la activa (`activeId` de otro, o el suyo con `here: false`) se pausa.
- Sin red, la app de Android funciona exactamente como ahora: sin conexión al canal no hay activo remoto y los mandos son los locales.
- Nada de gastar batería: en Android el socket solo está abierto si la app está en primer plano **o** el servicio de reproducción está sonando (y hay red y sesión).
- El servidor no escribe `playback` por esta función: «seguir por donde iba» (`/me/playback`) sigue igual que ahora.
- Las pruebas no salen a internet ni tocan el servidor de casa. Las pruebas instrumentadas de Android, solo en el emulador, nunca en el móvil.
- `api/openapi.yaml` documenta la ruta nueva `GET /devices/socket` (lo exige `tests/server/openapi.test.ts`, que compara las rutas de la app con el contrato).
- Desplegar no forma parte de este plan (necesita permiso de Nimex aparte).
- Comprobaciones del servidor y la web: `pnpm typecheck`, `pnpm lint`, `pnpm test`, `pnpm test:e2e` (después `fuser -k 4310/tcp 4311/tcp 4312/tcp`).
- Comprobaciones de la app: `source ~/Android/env.sh && cd android && ./gradlew testDebugUnitTest lintDebug assembleRelease assembleDebugAndroidTest`.

## Review Focus

1. **Dos dispositivos empiezan a sonar casi a la vez** (play en el coche mientras suena en el PC, o dos pestañas) → gana el último que el servidor recibe; el otro se pausa al recibir `devices` y pasa a mando. Pruebas en las Tareas 1, 4 y 6.
2. **El que suena pierde la red** (móvil en un túnel) → a los 40 s sale de la lista, los mandos enseñan la última canción en pausa y el servidor no pisa `/me/playback`, así que el móvil sigue sin red y luego sube lo suyo como hasta ahora. Pruebas en las Tareas 1, 2 y 6.
3. **La sesión se cierra o la cuenta se desactiva con el socket abierto** → el servidor cierra con 4401 en el siguiente barrido; la web no entra en un bucle de reconexión y la app suelta la conexión al cerrar sesión. Pruebas en las Tareas 2, 3 y 6.
4. **Dos pestañas del mismo equipo pulsan play** → gana la última y la otra se pausa y hace de mando con «Suena en otra pestaña»; y si se cierra la pestaña que sonaba mientras otra del mismo equipo sigue abierta, el dispositivo no sale de la lista (los demás reciben `ended` y la que queda puede seguir). Pruebas en las Tareas 1, 4 y 5.
5. **Pasar la música (o mandar otra cola) a una pestaña donde el navegador no deja sonar sin un clic** → la pestaña carga la cola, publica `playing: false` y el mando enseña «Reproducir»; nada finge que suena. Prueba en la Tarea 4.

## Protocolo (lo comparten las Tareas 1–8)

Mensajes JSON de texto por `wss://<host>/api/v1/devices/socket`. Tipos en `src/api/devices.ts` (el servidor ya importa tipos de `src/api`, y el Dockerfile copia esa carpeta):

```ts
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
  | { type: 'hello'; device: DeviceInfo }          // el primero, en ≤ 10 s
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
```

Reglas del servidor (las prueba la Tarea 1). Un dispositivo es un id con un conjunto de conexiones; el activo es un dispositivo y, dentro de él, la **conexión activa** (la que suena o ejecuta). Cada conexión tiene su `lastUsed`: el último `hello`, `state` u orden/traspaso/nombre que mandó.
- `state` de la conexión activa → guarda `lastState` y reparte `state` a todas las demás conexiones de la cuenta (también a las otras pestañas del mismo equipo). `state` con `playing: true` de cualquier otra conexión → esa pasa a ser la activa y su id el `activeId` (`devices` a todas y su `state`). `state` en pausa de una conexión que no es la activa → se ignora. `progress` solo cuenta si viene de la conexión activa.
- `command` → a la conexión activa (o, si el activo ya no tiene una que suene, a la de `lastUsed` más reciente de ese dispositivo); `playQueue` se resuelve contra `tracks_view` (`available = 1`), quitando lo que no exista. Sin activo: `error` «No hay ningún dispositivo sonando.»; sin canciones válidas: «Esas canciones ya no están.».
- `transfer {to}` → si `to` no está conectado en esta cuenta: «Ese dispositivo ya no está conectado.»; si ya es el activo, nada. Si no: la conexión de `to` que esté sonando o, si ninguna, la de `lastUsed` más reciente pasa a ser la activa; `activeId = to`, `devices` a todas y `takeover` a esa conexión con `playback` sacado de `lastState` (o, sin él, de lo guardado en `/me/playback`) y `play = lastState?.playing ?? false`.
- `rename {name}` → cambia el nombre del dispositivo de esa conexión y manda `devices` a todas las conexiones de la cuenta. El último `hello` o `rename` manda.
- Se cierra (o muere en el barrido) la conexión activa → `activeId = null`, `devices` y `ended { playback: <lastState en pausa> }` a todas las demás; `lastState = null`. El dispositivo sigue en la lista mientras le quede alguna conexión; sale cuando se va la última. Nunca escribe en `playback`.

Lado del cliente: cada conexión es **mando** si hay `activeId` y no es `activeId === propio && here`. Franja: «Escuchando en <nombre del activo>» si el activo es otro; «Suena en otra pestaña» si el activo es el propio y `here` es false. Si suena aquí y pasa a ser mando, se pausa.

Identidad: web, `crypto.randomUUID()` en `localStorage['op.deviceId']` (uno por navegador, compartido por sus pestañas y para siempre), nombre `localStorage['op.deviceName']` o, si no hay, `deviceLabel(navigator.userAgent)` de `src/player/snapshot.ts` («Chrome en Linux»), `kind` `'phone'` si el UA dice iPhone o Android, si no `'computer'`. Android, UUID en un DataStore propio `device` (por instalación; las reglas de copia ya lo excluyen), nombre el guardado en ese DataStore o, si no hay, el de Ajustes (`Settings.Global.DEVICE_NAME`, «Xiaomi 14T») o «Fabricante Modelo», `kind` `'phone'`. Validación del servidor y de los clientes: `id` `^[A-Za-z0-9-]{8,64}$`, nombre 1–60 caracteres tras recortar.

## Mapa de archivos

| Archivo | Qué hace |
|---|---|
| `src/api/devices.ts` (nuevo) | Tipos y constantes del protocolo |
| `api/devices-examples.json` (nuevo) | Un ejemplo de cada mensaje; lo leen las pruebas del servidor y de Android |
| `server/devices/protocol.ts` (nuevo) | `parseClientMessage`: valida lo que llega |
| `server/devices/hub.ts` (nuevo) | Registro en memoria por cuenta, sin `ws` |
| `server/devices/routes.ts`, `server/devices/socket.ts` (nuevos) | Ruta del WebSocket y el `WebSocketServer` |
| `server/me/playback.ts` (nuevo) | Leer y resolver la cola guardada (lo comparten `/me/playback` y el hub) |
| `docker/nginx.conf`, `vite.config.ts` | Pasar el `Upgrade` a la API |
| `src/player/deviceLink.ts` (nuevo) | Conexión de la web: hello, pong, reconexión |
| `src/player/remote.ts` (nuevo) | Funciones puras: identidad, órdenes, estado que se publica |
| `src/player/devices.ts` (nuevo) | Estado de dispositivos y pegamento con el reproductor |
| `src/player/store.ts`, `audio.ts`, `resume.ts` | Modo «suena en otro» |
| `src/player/DevicesButton.tsx`, `RemoteBanner.tsx` (nuevos) | Botón, selector y franja |
| `android/.../devices/*` (nuevo) | Protocolo, identidad, conexión y órdenes |
| `android/.../ui/RemoteAwareControls.kt`, `ui/player/{DevicesSheet.kt,RemoteBanner.kt}` (nuevos) | Mandos y selector en la app |

---

### Task 1: Servidor — protocolo y registro de dispositivos

**Files:**
- Create: `src/api/devices.ts`, `api/devices-examples.json`, `server/devices/protocol.ts`, `server/devices/hub.ts`, `server/me/playback.ts`
- Modify: `server/me/routes.ts` (el `GET`/`PUT /me/playback` usan `server/me/playback.ts`, sin cambiar la respuesta)
- Test: `tests/server/devices-protocol.test.ts`, `tests/server/devices-hub.test.ts`; `tests/server/me.test.ts` sigue verde

**Interfaces:**
- Produces:
  - `src/api/devices.ts`: lo de la sección «Protocolo».
  - `api/devices-examples.json`: `{ "client": { "hello", "state", "progress", "command_seek", "command_playQueue", "transfer", "rename", "pong" }, "server": { "devices", "state", "command_next", "command_playQueue", "takeover", "ended", "ping", "error" } }`, con ids de 32 hex, `device` `{ "id": "3f1c2a9e-0000-4000-8000-000000000001", "name": "Chrome en Linux", "kind": "computer" }` y una `Track` completa en los del servidor.
  - `server/devices/protocol.ts`: `parseClientMessage(raw: string): ClientMessage | null` — null si no es JSON o no cuadra con las reglas de arriba (`state`: `trackIds` 1–1000 de ≤ 64 caracteres, `order` permutación, `index` dentro, `positionMs` 0–24 h, `volume` 0–1; `playQueue`: 1–1000 ids, `index` dentro; `seek` ≥ 0; `repeat` `'off' | 'all' | 'one'`; nombre de `hello` y `rename` 1–60). Recorta el nombre.
  - `server/me/playback.ts`:
    ```ts
    export interface SavedQueue { trackIds: string[]; order: number[]; index: number; positionMs: number; shuffle: boolean; repeat: Repeat; device: string | null; updatedAt: number }
    export function loadPlayback(db: DatabaseSync, userId: string): Playback | null; // lo de GET /me/playback
    export function playbackFrom(db: DatabaseSync, q: SavedQueue): Playback | null;  // resuelve y renumera como hoy
    export function tracksByIds(db: DatabaseSync, ids: string[]): Track[];           // disponibles, en ese orden
    ```
  - `server/devices/hub.ts`:
    ```ts
    export interface DeviceConn { sessionHash: string; send(msg: ServerMessage): void; close(code: number, reason: string): void }
    export interface HubDeps {
      now: () => number;
      tracks: (ids: string[]) => Track[];
      playback: (q: SavedQueue) => Playback | null;
      saved: (userId: string) => Playback | null;
      sessionValid: (sessionHash: string) => boolean;
    }
    export interface Hub {
      join(userId: string, device: DeviceInfo, conn: DeviceConn): 'ok' | 'full'; // mismo id: se añade a sus conexiones
      leave(userId: string, conn: DeviceConn): void; // el dispositivo sale cuando se va su última conexión
      receive(userId: string, conn: DeviceConn, msg: Exclude<ClientMessage, { type: 'hello' }>): void;
      sweep(): void;      // ping a todas; fuera (4002) las que llevan > DEAD_AFTER_MS sin mensaje; 4401 si la sesión no vale
      size(): number;     // conexiones abiertas (para el temporizador del barrido)
      view(userId: string): { devices: DeviceInfo[]; activeId: string | null; activeConn: DeviceConn | null };
    }
    export function makeHub(deps: HubDeps): Hub;
    ```
    Internamente, por cuenta: `Map<deviceId, { info: DeviceInfo; conns: Map<DeviceConn, { lastSeen: number; lastUsed: number }> }>`, `activeId`, `activeConn`, `lastState`. Al `join`, la conexión nueva recibe `devices` (y `state` si hay activo con `lastState`); las demás, `devices`. `devices` se calcula para cada destinatario (`here = conn === activeConn`). Cualquier mensaje actualiza `lastSeen`.

- [ ] **Step 1: Pruebas que fallan.** `tests/server/devices-protocol.test.ts`: cada ejemplo de `client` en `api/devices-examples.json` pasa `parseClientMessage(JSON.stringify(x))` y vuelve igual (`toEqual`); devuelven null: `'{'`, `{type:'nada'}`, `hello` con id `'x'`, nombre de 61 caracteres, `kind: 'tv'`, `state` con 1001 ids, `order` `[0,0]`, `index` 5 con 2 canciones, `volume` 1.5, `seek` −1, `playQueue` con `trackIds: []`, `repeat: 'loop'`, `rename` con `'   '` o 61 caracteres; `hello` con nombre `'  Chrome en Linux '` sale recortado. `tests/server/devices-hub.test.ts` (conexiones falsas que guardan lo recibido y su cierre; `tracks`/`playback`/`saved` falsos con un mapa de canciones; `now` controlado):
  - `'cada cuenta ve solo sus dispositivos'`: u1 A y B, u2 C → el último `devices` de A tiene `[A, B]` y `activeId: null`; el de C, solo `[C]`.
  - `'varias pestañas con el mismo id son un solo dispositivo'`: u1 A1 y A2 (id A) y B → `devices` con `[A, B]`.
  - `'el que empieza a sonar pasa a activo y los demás de su cuenta reciben su estado'`: A manda `state` `playing: true` → A: `devices` con `activeId: 'A'`, `here: true`; B: `activeId: 'A'`, `here: false`; B: `{ type: 'state', deviceId: 'A', state: { track: <T1>, index: 0, length: 2, positionMs: 1000, playing: true, shuffle: false, repeat: 'off', volume: 1 } }`; A no recibe su propio `state`; C no recibe nada.
  - `'un estado en pausa de quien no suena no cambia nada'` y `'progress de quien no es el activo se ignora'`.
  - `'el último que empieza a sonar gana'` (Review Focus 1): A activo sonando; B manda `state` `playing: true` → todos reciben `activeId: 'B'`.
  - `'dos pestañas del mismo equipo: gana la última'` (Review Focus 4): A1 suena; A2 manda `state` `playing: true` → A1 recibe `activeId: 'A'`, `here: false` y A2 `here: true`; A1 recibe el `state` de A2.
  - `'la orden va a la pestaña que suena, o si no a la última usada'`: A1 y A2, A2 suena → `next` de B llega solo a A2. Sin `lastState` sonando y con A activo por traspaso, la orden va a la de `lastUsed` más reciente (la que mandó `hello` o una orden la última, según `now`).
  - `'cerrar la pestaña que suena no quita el equipo'` (Review Focus 4): A1 suena, A2 abierta; `leave(A1)` → B y A2 reciben `devices` con `[A, B]`, `activeId: null`, y `ended`; `leave(A2)` → A sale de la lista.
  - `'cambiar el nombre lo ven todos al momento'`: A manda `rename {name: 'Sobremesa-PC'}` → A, B (y otras pestañas de A) reciben `devices` con ese nombre; C (u2) no recibe nada.
  - `'las órdenes van solo al que suena; playQueue llega con las canciones'`: con A activo, B manda `playQueue` `['t1', 'borrada', 't2']`, `index: 1` → A recibe `{ type: 'command', command: { kind: 'playQueue', tracks: [<t1>, <t2>], index: 1, shuffle: false } }`; B no recibe nada; con solo ids inexistentes → B recibe `error` «Esas canciones ya no están.»; sin activo → «No hay ningún dispositivo sonando.».
  - `'una orden o un traspaso no cruzan de cuenta'`: C (u2) manda `pause` y `transfer {to: 'A'}` con A activo en u1 → C recibe los `error` («No hay ningún dispositivo sonando.» / «Ese dispositivo ya no está conectado.») y A no recibe nada.
  - `'pasar la música: el nuevo recibe la cola, el punto y la pausa'`: A activo, `lastState` en pausa en 42 s; B manda `transfer {to: 'B'}` → todos `activeId: 'B'`; B recibe `takeover` con `playback.positionMs` 42000, las canciones resueltas y `play: false`. Sin `lastState`, `takeover.playback` es lo de `saved(userId)`.
  - `'si el que suena se va, los demás reciben ended con lo último en pausa'` (Review Focus 2): `leave` de A → B recibe `devices` sin A, `activeId: null` y `ended` con `playback.positionMs` el último y canciones; `saved` y el resto de dependencias no escriben nada (no hay función de escritura en `HubDeps`).
  - `'el barrido manda ping y quita a quien lleva 40 s callado'`: `sweep()` a los 15 s → `ping` a todos; A responde `pong`, B no; `sweep()` a los 40 001 ms → B cerrado con 4002 y A recibe `devices` sin B.
  - `'sesión que ya no vale: 4401'` (`sessionValid` devuelve false para el hash de A).
  - `'como mucho 20 conexiones por cuenta'`: la 21.ª `join` devuelve `'full'` (aunque repita un id).
- [ ] **Step 2:** `pnpm test tests/server/devices-protocol.test.ts tests/server/devices-hub.test.ts` → FAIL (no existen los módulos).
- [ ] **Step 3:** Implementar los cinco archivos y pasar `/me/playback` a `server/me/playback.ts`.
- [ ] **Step 4:** `pnpm test && pnpm typecheck && pnpm lint` → verde (incluido `tests/server/me.test.ts`).
- [ ] **Step 5: Commit** `Dispositivos: protocolo y registro en memoria por cuenta`.

### Task 2: Servidor — el WebSocket, su autenticación y los proxies

**Files:**
- Modify: `package.json` + `pnpm-lock.yaml` (`pnpm add ws@^8` y `pnpm add -D @types/ws@^8`), `server/auth.ts`, `server/app.ts`, `server/index.ts`, `api/openapi.yaml`, `docker/nginx.conf`, `vite.config.ts`, `tests/server/helpers.ts`
- Create: `server/devices/socket.ts`, `server/devices/routes.ts`
- Test: `tests/server/devices-socket.test.ts`, `tests/server/nginx.test.ts`

**Interfaces:**
- Consumes: `makeHub`, `parseClientMessage`, `tracksByIds`, `playbackFrom`, `loadPlayback` (Tarea 1).
- Produces:
  - `Auth.sessionValid(sessionHash: string): boolean` (sesión sin caducar y usuario no desactivado).
  - `server/devices/socket.ts`: `makeWss(): WebSocketServer` → `new WebSocketServer({ noServer: true, maxPayload: MAX_MESSAGE_BYTES })`.
  - `server/devices/routes.ts`: `deviceRoutes(hub: Hub, auth: Auth, opts: { helloTimeoutMs: number; sweepEveryMs: number }): Hono<AppEnv>` con `GET /devices/socket` = `auth.requireUser` → comprobación de origen → `upgradeWebSocket` de `@hono/node-server`. Origen: si hay cabecera `Origin` y su `host` no es la cabecera `Host`, 403 «Origen no permitido.» (la app de Android no manda `Origin`). Sin `hello` válido en `helloTimeoutMs` o con un primer mensaje que no es `hello` → cierre 4001; `join` = `'full'` → 4008 «Demasiadas conexiones abiertas.»; más de `RATE_LIMIT` → 4429; mensaje inválido después del `hello` → `error` «Mensaje no válido.» sin cerrar. El barrido (`setInterval(hub.sweep, sweepEveryMs).unref()`) solo corre mientras `hub.size() > 0`.
  - `AppDeps.devices?: { hub?: Hub; helloTimeoutMs?: number; sweepEveryMs?: number }` (por defecto un hub nuevo, `HELLO_TIMEOUT_MS`, `PING_EVERY_MS`).
  - `server/index.ts`: `serve({ fetch: app.fetch, port, websocket: { server: makeWss() } }, …)`.
  - `tests/server/helpers.ts`: `listen(app: Hono<AppEnv>): Promise<{ url: string; close(): Promise<void> }>` — `serve` en el puerto 0 con `makeWss()`; `url` = `ws://127.0.0.1:<puerto>`.
  - `docker/nginx.conf`: `location = /api/v1/devices/socket` con `proxy_pass http://omniplayer-api:3000`, `proxy_http_version 1.1`, `proxy_set_header Upgrade $http_upgrade`, `proxy_set_header Connection "upgrade"`, las mismas `Host`/`X-Forwarded-*` y `proxy_read_timeout 120s`. Cloudflare y Traefik pasan WebSocket sin configurar nada.
  - `vite.config.ts`: el proxy de `/api` con `ws: true` (desarrollo y `vite preview` de las E2E).
  - `api/openapi.yaml`: `/devices/socket: get:` con `101` («Se abre el canal de dispositivos; mensajes en `src/api/devices.ts` y ejemplos en `api/devices-examples.json`»), `401` y `403`.

- [ ] **Step 1: Pruebas que fallan.** `tests/server/devices-socket.test.ts` (cliente `WebSocket` de `ws`, que admite cabeceras; `makeTestApp` con `devices: { helloTimeoutMs: 200, sweepEveryMs: 50 }` y `listen`):
  - `'sin sesión, 401'` (evento `unexpected-response` con `statusCode` 401).
  - `'con cookie desde otro origen, 403; desde el mismo, abre'`: cabecera `Cookie: op_session=<token>` con `Origin: https://malo.test` → 403; con `Origin: http://127.0.0.1:<puerto>` → abre y tras `hello` recibe `devices`.
  - `'dos dispositivos de la misma cuenta se ven y otra cuenta no'` (`Bearer`): u1 A y B, u2 C → B recibe `devices` con A y B; C solo con C.
  - `'una orden llega al que suena'`: A manda `state` sonando con una canción de la biblioteca de prueba; B manda `next` → A recibe `{ type: 'command', command: { kind: 'next' } }`.
  - `'sin hello a tiempo se cierra con 4001'`.
  - `'un mensaje de más de 256 KiB cierra con 1009'`.
  - `'más de 100 mensajes en 10 s cierra con 4429'`.
  - `'cerrar sesión cierra el canal con 4401'` (Review Focus 3): A abierto; `POST /auth/logout` con su token → A recibe cierre 4401 en ≤ 1 s.
  - `'si el que suena se va, /me/playback no cambia'` (Review Focus 2): `PUT /me/playback` y anotar `updatedAt`; A suena (state), A cierra → B recibe `ended`; `GET /me/playback` tiene el mismo `updatedAt` y `positionMs`.

  `tests/server/nginx.test.ts`: `'nginx deja pasar el WebSocket de dispositivos'` — el bloque `location = /api/v1/devices/socket` de `docker/nginx.conf` contiene `proxy_set_header Upgrade $http_upgrade`, `proxy_set_header Connection "upgrade"` y `proxy_http_version 1.1`.
- [ ] **Step 2:** `pnpm test tests/server/devices-socket.test.ts tests/server/nginx.test.ts tests/server/openapi.test.ts` → FAIL.
- [ ] **Step 3:** Instalar `ws` y `@types/ws`; implementar.
- [ ] **Step 4:** `pnpm test && pnpm typecheck && pnpm lint` → verde.
- [ ] **Step 5: Commit** `Dispositivos: canal WebSocket autenticado (y nginx lo deja pasar)`.

### Task 3: Web — la conexión

**Files:**
- Create: `src/player/deviceLink.ts`, `src/player/remote.ts`
- Test: `tests/web/device-link.test.ts`, `tests/web/remote-pure.test.ts`

**Interfaces:**
- Consumes: protocolo (Tarea 1).
- Produces:
  - `src/player/deviceLink.ts`:
    ```ts
    export interface SocketLike { send(data: string): void; close(code?: number): void; onopen: (() => void) | null; onmessage: ((e: { data: string }) => void) | null; onclose: ((e: { code: number }) => void) | null }
    export type LinkStatus = 'off' | 'connecting' | 'open';
    export interface DeviceLinkOptions {
      url: string;
      device: () => DeviceInfo;                 // se vuelve a leer en cada hello (el nombre puede haber cambiado)
      onMessage: (msg: ServerMessage) => void;  // `ping` no llega aquí: lo contesta el propio link
      onStatus: (s: LinkStatus) => void;
      onUnauthorized: () => void;               // cierre 4401: no reconecta
      open?: (url: string) => SocketLike;       // por defecto `new WebSocket(url)`
    }
    export class DeviceLink { constructor(o: DeviceLinkOptions); start(): void; stop(): void; send(msg: ClientMessage): boolean }
    export const socketUrl = (loc: { protocol: string; host: string }) => string; // ws(s)://host + DEVICES_PATH
    ```
    Reintentos con `RECONNECT_MS` (se reinicia al abrir); sin ningún mensaje en `DEAD_AFTER_MS` cierra y reconecta; `send` sin conexión devuelve false y no encola; 4008 espera 30 s.
  - `src/player/remote.ts` (puro):
    ```ts
    export function deviceInfo(ua: string, id: string, storage?: Storage): DeviceInfo; // nombre con deviceName()
    export function deviceId(storage?: Storage): string;    // localStorage['op.deviceId'], lo crea si no hay
    export function deviceName(ua: string, storage?: Storage): string; // localStorage['op.deviceName'] o deviceLabel(ua)
    export function saveDeviceName(raw: string, storage?: Storage): string | null; // recorta; 1–60 → lo guarda y lo devuelve, si no null
    export function playQueueCommand(tracks: Track[], startIndex: number, shuffle: boolean): Command; // ventana de 1000: desde max(0, start − 200)
    export function deviceStateOf(queue: Queue | null, positionMs: number, playing: boolean, volume: number): DeviceState | null; // usa snapshot()
    export function remoteQueue(s: RemoteState): Queue | null; // una sola canción, con shuffle y repeat del remoto
    export function positionNow(s: RemoteState, receivedAt: number, now: number): number;    // avanza si suena, sin pasar de la duración
    ```

- [ ] **Step 1: Pruebas que fallan.** `tests/web/device-link.test.ts` (socket falso y `vi.useFakeTimers()`):
  - `'al abrir manda hello con el dispositivo'`; `'contesta pong al ping y no lo pasa a onMessage'`.
  - `'40 s sin nada: cierra y reconecta'` (a los 40 000 ms `close`; a los 41 000 ms otro `open`).
  - `'reintenta a 1, 2, 5, 10 y 30 s'` (y 30 s después).
  - `'con 4401 avisa y no reintenta'` (Review Focus 3): `onUnauthorized` una vez y ningún `open` en 120 s.
  - `'al reconectar, el hello lleva el nombre de ahora'`: `device()` devuelve otro nombre tras el cierre → el segundo `hello` lo lleva.
  - `'stop cierra y no reintenta'`; `'send sin conexión devuelve false'`.

  `tests/web/remote-pure.test.ts`: `deviceInfo` con un UA de Chrome en Linux → `{ name: 'Chrome en Linux', kind: 'computer' }`, Safari en iPhone → `{ name: 'Safari en iPhone', kind: 'phone' }`; `deviceId` repite el mismo id con el mismo `localStorage` (como dos pestañas); `deviceName` sin nada guardado da `deviceLabel` y, tras `saveDeviceName('  Sobremesa-PC ')`, «Sobremesa-PC»; `saveDeviceName('   ')` y de 61 caracteres → null y no cambia lo guardado; `playQueueCommand` de 1500 canciones empezando en 1200 → 1000 ids, el primero `t1000`, `index: 200`; con 3 → `{ kind: 'playQueue', trackIds: ['a','b','c'], index: 2, shuffle: false }`; `deviceStateOf` copia cola, orden, índice, posición redondeada, `playing` y `volume`; `positionNow` con 5000 ms, sonando, recibido hace 2 s → 7000, en pausa → 5000, y nunca más que `track.durationMs`.
- [ ] **Step 2:** `pnpm test tests/web/device-link.test.ts tests/web/remote-pure.test.ts` → FAIL.
- [ ] **Step 3:** Implementar.
- [ ] **Step 4:** `pnpm test && pnpm typecheck && pnpm lint` → verde.
- [ ] **Step 5: Commit** `Web: conexión con el canal de dispositivos`.

### Task 4: Web — el reproductor sabe si suena aquí o en otro

**Files:**
- Create: `src/player/devices.ts`
- Modify: `src/player/store.ts`, `src/player/audio.ts`, `src/player/resume.ts`, `src/ui/Layout.tsx`
- Test: `tests/web/remote-player.test.ts` (`// @vitest-environment jsdom`; `HTMLMediaElement.prototype.play` = `vi.fn(() => Promise.reject(new DOMException('', 'NotAllowedError')))` y `pause` = `vi.fn()`)

**Interfaces:**
- Consumes: `DeviceLink`, `socketUrl`, funciones de `remote.ts` (Tarea 3).
- Produces:
  - `PlayerState` gana `remote: { deviceId: string; name: string; otherTab: boolean } | null` (`otherTab`: suena otra pestaña de este mismo equipo), `enterRemote(r: { deviceId: string; name: string; otherTab: boolean }): void` (para y descarga el audio local con `engine.stop()`), `applyRemote(s: RemoteState): void` (espeja en `current`, `isPlaying`, `positionMs`, `durationMs`, `queue = remoteQueue(s)`, `volume`; no escribe en `localStorage`), `leaveRemote(): void` (quita el espejo y vuelve al volumen guardado). Y `export function setCommandSender(fn: ((c: Command) => void) | null): void` en `store.ts`.
  - Con `remote` puesto, las acciones mandan órdenes y no tocan el audio: `playList` → `playQueueCommand`; `toggle` → `pause`/`play` según el espejo; `next`, `prev`; `seek(ms)` → `seek`; `toggleShuffle` → `{ kind: 'shuffle', on: !actual }`; `cycleRepeat` → `{ kind: 'repeat', mode: <siguiente de off→all→one→off> }`; `setVolume(v)` → `volume`; `toggleMute` → `volume` 0 o el último.
  - `audio.ts`: los oyentes del `<audio>` no hacen nada mientras `remote` está puesto.
  - `resume.ts`: ni guarda ni carga mientras `remote` está puesto; exporta `reloadPlayback(): Promise<void>` (su `load()`).
  - `src/player/devices.ts`:
    ```ts
    export interface DevicesView { status: LinkStatus; selfId: string; devices: DeviceInfo[]; activeId: string | null; here: boolean; transfer(deviceId: string): void; rename(name: string): boolean }
    export const useDevices: UseBoundStore<StoreApi<DevicesView>>;
    export function handleServerMessage(msg: ServerMessage, send: (m: ClientMessage) => boolean): void;
    export function useDeviceLink(): void; // en Layout: abre al tener sesión, cierra al salir o cambiar de cuenta
    ```
    `handleServerMessage`: `devices` en el que esta conexión es mando (hay `activeId` y no es `activeId === selfId && here`) → `enterRemote` con `otherTab = activeId === selfId` (y si aquí sonaba, se calla); si no → `leaveRemote` si hacía falta. `state` → `applyRemote` y un temporizador de 500 ms que avanza `positionMs` con `positionNow`. `command` (solo si `remote` es null) → `engine.play()`, `engine.pause()`, `next()`, `prev()`, `seek()`, `playList(tracks, index, { shuffle })`, `toggleShuffle()` si hace falta, la cola con `repeat: mode`, `setVolume(value)`. `takeover` → `leaveRemote`, `restore(playback)`, `engine.play()` si `play`, y publica. `ended` → `leaveRemote` y `restore(playback)` en pausa. Al cerrarse la conexión → `leaveRemote` y `reloadPlayback()`. `onUnauthorized` → `api('/auth/me')` (la app ya manda a «Entrar» si caducó).
    Publicar: sin `remote`, si este es el activo **o** está sonando, `state` 300 ms después de cambiar canción, play/pausa, aleatorio, repetición, cola, volumen o un salto de más de 1,5 s; y `progress` cada `PROGRESS_EVERY_MS` mientras suena y es el activo. `transfer(id)` manda `{ type: 'transfer', to: id }`. `rename(name)` → `saveDeviceName`; si vale, manda `{ type: 'rename', name }` y devuelve true; si no, false. Las demás pestañas leen el nombre de `localStorage` en su siguiente `hello`; la lista ya la actualiza el servidor.

- [ ] **Step 1: Pruebas que fallan** en `tests/web/remote-player.test.ts` (`setCommandSender(spy)`, `send` espía):
  - `'en modo mando, cada control manda su orden y no toca el audio'`: `enterRemote` + `applyRemote` (sonando, `shuffle: false`, `repeat: 'off'`) → `playList(tres, 2)`, `toggle()`, `next()`, `prev()`, `seek(30_000)`, `toggleShuffle()`, `cycleRepeat()`, `setVolume(0.5)` mandan `playQueue` (index 2), `pause`, `next`, `prev`, `{ kind: 'seek', positionMs: 30000 }`, `{ kind: 'shuffle', on: true }`, `{ kind: 'repeat', mode: 'all' }`, `{ kind: 'volume', value: 0.5 }`; `HTMLMediaElement.prototype.play` no se llama y `localStorage['op.volume']` no cambia.
  - `'si otro pasa a ser el activo mientras aquí suena, aquí se calla'` (Review Focus 1): tras `playList` local e `isPlaying: true`, `handleServerMessage({ type: 'devices', devices: [self, otro], activeId: 'otro', here: false })` → `remote.name` es el del otro, `otherTab: false`, `pause` llamado y el `<audio>` sin `src`.
  - `'si otra pestaña de este equipo empieza a sonar, esta se calla'` (Review Focus 4): sonando aquí, `devices` con `activeId: selfId, here: false` → `remote.otherTab: true` y `pause` llamado; luego `here: true` → `remote` null.
  - `'cambiar el nombre'`: `rename('  Sobremesa-PC ')` → true, `localStorage['op.deviceName']` «Sobremesa-PC» y `send` recibe `{ type: 'rename', name: 'Sobremesa-PC' }`; `rename('')` → false y no se manda nada.
  - `'el estado del que suena se ve aquí'`: `state` → `current.id`, `isPlaying: true`, `positionMs` del mensaje.
  - `'si el que suena se va, queda lo último en pausa'`: `ended` → `remote` null, `current` la de `playback`, `isPlaying: false`, `positionMs` el de `playback`.
  - `'al recibir la música carga la cola y la publica'`: `takeover { play: true }` → `remote` null, `current` del `playback`; `send` recibe un `state` con sus `trackIds`.
  - `'si el navegador no deja sonar, se publica en pausa'` (Review Focus 5): `command playQueue` siendo el activo, con `play` rechazado → el último `state` enviado tiene `playing: false` y `isPlaying` es false.
  - `'una orden next siendo el activo pasa de canción'`.
- [ ] **Step 2:** `pnpm test tests/web/remote-player.test.ts` → FAIL.
- [ ] **Step 3:** Implementar; `useDeviceLink()` en `Layout` junto a `useResume()`.
- [ ] **Step 4:** `pnpm test && pnpm typecheck && pnpm lint` → verde.
- [ ] **Step 5: Commit** `Web: suena aquí o en otro dispositivo, y los controles mandan órdenes`.

### Task 5: Web — botón, selector, franja y pruebas E2E

**Files:**
- Create: `src/player/DevicesButton.tsx`, `src/player/RemoteBanner.tsx`, `tests/e2e/devices.spec.ts`
- Modify: `src/player/PlayerDock.tsx`, `src/player/NowPlaying.tsx`, `tests/e2e/mine.spec.ts`

**Interfaces:**
- Consumes: `useDevices`, `usePlayer().remote` (Tarea 4); `createUser`, `loginAs`, `openAlbum` de `tests/e2e/helpers.ts`.
- Produces:
  - `<DevicesButton className? />`: solo con `status === 'open'`; botón con el icono `Speaker` de lucide y `aria-label="Dispositivos"` (lila si suena en otro). Abre un panel `role="dialog" aria-label="Dispositivos"` con el título «Dispositivos» y una `list`; cada fila es un `button` con icono `Laptop` o `Smartphone`, el nombre y, debajo, «Este dispositivo» si es el propio; la activa lleva `aria-current="true"`, el nombre en `text-lilac` y el icono `Volume2`. Pulsar una fila que no es la activa llama a `transfer(id)` y cierra. La fila propia lleva al lado un botón «Cambiar nombre» que la convierte en un campo «Nombre del dispositivo» (máx. 60, con el nombre actual) y «Guardar»; si `rename` devuelve false, «Escribe un nombre de 1 a 60 caracteres.». Con solo el propio, debajo: «Abre OmniPlayer con tu cuenta en otro dispositivo para verlo aquí.». Escape y clic fuera cierran.
  - `<RemoteBanner />`: con `remote`, una franja `bg-violet` con «Escuchando en <nombre>», o «Suena en otra pestaña» si `remote.otherTab` (y el icono `Speaker`).
  - `PlayerDock`: la franja encima de la barra (móvil y escritorio, donde va `notice`); `DevicesButton` a la izquierda del volumen en escritorio y entre ♥ y ▶ en el móvil. `NowPlaying`: la franja bajo la cabecera y `DevicesButton` junto a los ajustes de calidad.

- [ ] **Step 1: Pruebas que fallan.** `tests/e2e/devices.spec.ts`:
  - `'desde otra sesión se cambia la canción que suena aquí'`: `createUser('lucia@test', 'Lucía')`; `a` y `b` con `loginAs`. En `a`, Hybrid Theory → «Papercut». En `b`, el reproductor muestra `/Escuchando en Chrome en/` y «Papercut». En `b`, Meteora → «Numb» → en `a` el reproductor contiene «Numb» y el `src` del `<audio>` de `a` cambia; en `b` no hay `<audio>` con `src` o está en pausa (nunca dos sonando). En `b`, «Dispositivos» → hay dos filas, una con «Este dispositivo» y otra con `aria-current="true"`; pulsar la de «Este dispositivo» → en `b` desaparece la franja y su `<audio>` tiene `src` de Numb; en `a` aparece `/Escuchando en Chrome en/` y su `<audio>` está en pausa. En `a`, «Dispositivos» → «Cambiar nombre» → «Sobremesa-PC» → «Guardar» → en `b` el selector enseña «Sobremesa-PC» sin recargar.
  - `'dos pestañas del mismo navegador son un solo dispositivo'` (Review Focus 4): `createUser('ines@test', 'Inés')`; `p1 = await loginAs(browser, 'ines@test')`, `p2 = await p1.context().newPage()` en `/`. En `p1`, «Papercut»; en `p2`, la franja dice «Suena en otra pestaña» y «Dispositivos» tiene una sola fila, con «Este dispositivo» y `aria-current="true"`. Cerrar `p1` → en `p2` desaparece la franja, la lista sigue con su fila y el reproductor sigue visible con el botón «Reproducir».
  - `'otra cuenta no ve tus dispositivos'`: `createUser('pablo@test', 'Pablo')` y `createUser('mario@test', 'Mario')`; Pablo pone «Papercut»; Mario pone «Viento» (Pampa) → en Mario no hay franja y su «Dispositivos» tiene una sola fila («Este dispositivo»); en Pablo tampoco hay franja y su «Dispositivos» tiene una sola fila.
  - `tests/e2e/mine.spec.ts`, porque ahora otra sesión abierta hace de mando:
    - `'seguir por donde iba en otro dispositivo…'`: antes de entrar con el otro contexto, `await page.close()` (el primero ya no está) → el resto de la prueba igual.
    - `'y al revés…'`: el `PUT /me/playback` tras pulsar «Papercut» en `other` se espera en `page` (el que suena) y no en `other`; el resto igual.
- [ ] **Step 2:** `pnpm test:e2e tests/e2e/devices.spec.ts tests/e2e/mine.spec.ts` → FAIL; `fuser -k 4310/tcp 4311/tcp 4312/tcp`.
- [ ] **Step 3:** Implementar.
- [ ] **Step 4:** `pnpm typecheck && pnpm lint && pnpm test && pnpm test:e2e` → verde; `fuser -k 4310/tcp 4311/tcp 4312/tcp`.
- [ ] **Step 5: Commit** `Web: selector de dispositivos y «Escuchando en…»`.

### Task 6: Android — protocolo, identidad y conexión

**Files:**
- Create: `android/app/src/main/java/dev/nimex/omniplayer/devices/{DeviceMessages.kt,DeviceIdentity.kt,LinkPolicy.kt,DeviceLink.kt}`
- Modify: `AppGraph.kt` (`deviceIdentity`, `devices`, limpieza al cerrar sesión), `MainActivity.kt` (`onStart`/`onStop`)
- Test: `test/.../devices/{DeviceMessagesTest.kt,DeviceNameTest.kt,LinkPolicyTest.kt,DeviceLinkTest.kt}`

**Interfaces:**
- Consumes: protocolo y `api/devices-examples.json` (Tarea 1); `PlaybackState`, `Track`, `capQueue`, `Connectivity`.
- Produces:
  - `DeviceMessages.kt` (`@Serializable`):
    ```kotlin
    data class DeviceInfo(val id: String, val name: String, val kind: String)
    data class DeviceState(val trackIds: List<String>, val order: List<Int>, val index: Int, val positionMs: Long, val playing: Boolean, val shuffle: Boolean, val repeat: String, val volume: Float)
    data class RemoteState(val track: Track? = null, val index: Int, val length: Int, val positionMs: Long, val playing: Boolean, val shuffle: Boolean, val repeat: String, val volume: Float)
    @JsonClassDiscriminator("kind") sealed interface Command // Play, Pause, Next, Prev (data object); Seek(positionMs: Long), PlayQueue(trackIds: List<String>, index: Int, shuffle: Boolean), Shuffle(on: Boolean), Repeat(mode: String), Volume(value: Float); @SerialName como en el protocolo
    @JsonClassDiscriminator("kind") sealed interface RemoteCommand // igual, pero PlayQueue(tracks: List<Track>, index: Int, shuffle: Boolean)
    sealed interface ClientMessage // Hello(device), State(state), Progress(positionMs, playing), SendCommand(command) = "command", Transfer(to), Rename(name), Pong
    sealed interface ServerMessage // Devices(devices, activeId: String?, here: Boolean = false), State(deviceId, state: RemoteState), RunCommand(command: RemoteCommand) = "command", Takeover(playback: PlaybackState?, play: Boolean), Ended(playback: PlaybackState?), Ping, Error(message)
    object DeviceJson { fun encode(m: ClientMessage): String; fun decode(text: String): ServerMessage? } // discriminador "type"; tipos desconocidos → null
    fun PlaybackState.toDeviceState(playing: Boolean, volume: Float): DeviceState? // con capQueue; null sin trackIds
    fun playQueueCommand(tracks: List<Track>, start: Int, shuffle: Boolean): Command.PlayQueue // misma ventana que la web
    ```
  - `DeviceIdentity.kt`: `fun deviceName(settingsName: String?, manufacturer: String, model: String): String`; `fun systemDeviceName(context: Context): String`; `fun validDeviceName(raw: String): String?` (recortado, 1–60, si no null); `class DeviceIdentity(store: DataStore<Preferences>, defaultName: () -> String) { suspend fun info(): DeviceInfo; suspend fun rename(raw: String): DeviceInfo? }` (claves `deviceId` y `deviceName`; el nombre es el guardado o `defaultName()` = `systemDeviceName`; `kind = "phone"`; el id no cambia nunca). DataStore `device` propio en `AppGraph`.
  - `LinkPolicy.kt`: `fun shouldConnect(foreground: Boolean, playing: Boolean, online: Boolean, loggedIn: Boolean): Boolean` = `(foreground || playing) && online && loggedIn`; `fun backoffMs(attempt: Int): Long` (1000, 2000, 5000, 10000, 30000…); `const val DEAD_AFTER_MS = 40_000L`, `const val PROGRESS_EVERY_MS = 5_000L`.
  - `DeviceLink.kt`:
    ```kotlin
    enum class LinkStatus { OFF, CONNECTING, OPEN }
    data class RemoteView(val deviceId: String, val name: String, val state: RemoteState?, val receivedAt: Long)
    data class DevicesState(val status: LinkStatus = LinkStatus.OFF, val selfId: String? = null, val devices: List<DeviceInfo> = emptyList(), val activeId: String? = null, val here: Boolean = false, val remote: RemoteView? = null)
    interface RemoteLink { val state: StateFlow<DevicesState>; fun send(command: Command); fun transfer(deviceId: String); suspend fun rename(name: String): Boolean }
    interface DeviceExecutor { fun run(command: RemoteCommand); fun takeover(playback: PlaybackState?, play: Boolean); fun restorePaused(playback: PlaybackState); fun otherIsActive() }
    class DeviceLink(
        http: OkHttpClient, baseUrl: () -> HttpUrl?, token: () -> String?, identity: DeviceIdentity,
        connectivity: Connectivity, loggedIn: StateFlow<Boolean>, scope: CoroutineScope,
        clock: () -> Long = System::currentTimeMillis, main: CoroutineDispatcher = Dispatchers.Main,
    ) : RemoteLink {
        @Volatile var executor: DeviceExecutor?
        fun start()                          // idempotente: observa red, sesión, primer plano y «sonando»
        fun setForeground(value: Boolean)
        fun setPlaying(value: Boolean)
        fun publish(state: DeviceState)      // solo si está abierto y (es el activo o state.playing)
        fun progress(positionMs: Long, playing: Boolean) // solo si es el activo
        suspend fun reset()                  // cierre de sesión: cierra y vacía el estado
    }
    ```
    Conecta con `http.newBuilder().pingInterval(20, SECONDS)` a `<base>/api/v1/devices/socket` con `Authorization: Bearer <token>` (sin `Origin`); al abrir, `hello` con `identity.info()`; `ping` → `pong`; `devices` en el que es mando (hay `activeId` y no es `activeId == selfId && here`) → `remote = RemoteView(...)` y `executor?.otherIsActive()`; `state` → `remote.state`; `command`/`takeover`/`ended` → `executor` en `main`; `rename(name)` → `identity.rename` y, si vale y está abierto, `Rename(name)` (false si no vale); 4401 → no reintenta. Al cerrarse o pasar a no querer conexión: `DevicesState()` (sin activo, como sin red).
  - `AppGraph`: `val devices: DeviceLink` (con `session.state.map { it is LoggedIn }.stateIn(appScope, Eagerly, false)`), `devices.start()` en `startAppSync()`; `{ devices.reset() }` el primero de `logoutCleanups`. `MainActivity.onStart` → `graph.devices.setForeground(true)`, `onStop` → `false`.

- [ ] **Step 1: Pruebas que fallan.**
  - `DeviceMessagesTest`: lee `File("../../api/devices-examples.json")` (como `BackupRulesTest`, desde `android/app`); cada ejemplo de `server` se decodifica a su clase (`Devices.devices[0].name == "Chrome en Linux"` y su `here`, `RunCommand(PlayQueue).tracks.size`, `Takeover.playback?.positionMs`, `Ping`, `Error.message`); `{"type":"nada"}` → null; `Hello`, `State`, `Progress`, `SendCommand(Seek)`, `SendCommand(PlayQueue)`, `Transfer`, `Rename` y `Pong` codificados son el mismo `JsonElement` que su ejemplo de `client`. `toDeviceState` con 1500 canciones deja 1000 y copia `playing` y `volume`; `playQueueCommand` igual que la web.
  - `DeviceNameTest`: `("Xiaomi 14T", "Xiaomi", "24072PX77G")` → «Xiaomi 14T»; `(null, "Xiaomi", "24072PX77G")` → «Xiaomi 24072PX77G»; `(null, "samsung", "SM-S918B")` → «Samsung SM-S918B»; `(null, "Google", "Google Pixel 8")` → «Google Pixel 8»; `("  ", …)` usa el fabricante y el modelo; más de 60 caracteres se corta a 60. `validDeviceName("  Coche ")` → «Coche»; `""` y 61 caracteres → null. `DeviceIdentity` (DataStore en un archivo temporal): `info()` dos veces da el mismo id; tras `rename("Móvil de Nimex")`, `info().name` es ese y el id no cambia; `rename("")` → null y el nombre sigue.
  - `LinkPolicyTest`: la tabla de `shouldConnect` (sin red o sin sesión, nunca; en segundo plano y en pausa, nunca) y `backoffMs(0..5)`.
  - `DeviceLinkTest` (MockWebServer con `withWebSocketUpgrade`, `FakeConnectivity`, dispatcher de prueba como `main`):
    - `conectaSoloEnPrimerPlanoOSonando`: sin nada, 0 peticiones; `setForeground(true)` → la petición lleva `Bearer tok` y el primer mensaje es `hello` con `kind` `phone`; `setForeground(false)` sin sonar → el servidor ve el cierre; `setPlaying(true)` → vuelve a abrir.
    - `sinRedNoConecta`: con la conectividad apagada y en primer plano, 0 peticiones; al volver la red, conecta.
    - `contestaPong`.
    - `otroActivoPasaAMandoYCallaEsteMovil` (Review Focus 1): `devices` con `activeId` de otro → `state.remote?.name` es el suyo y `otherIsActive()` llamado.
    - `alCortarseVuelveAComoSinRed` (Review Focus 2): el servidor cierra → `state.value` acaba en `DevicesState()` (sin activo ni `remote`).
    - `ordenesTraspasoYFinLleganAlEjecutor`: `command next`, `takeover` y `ended` → `run(Next)`, `takeover(…, true)`, `restorePaused(…)`.
    - `publicarSoloSiEsElActivoOSuena`: sin ser activo, `publish(enPausa)` no envía y `publish(sonando)` sí; `progress` solo siendo activo.
    - `cambiarNombreLoManda`: abierto, `rename("Coche")` → true y el servidor recibe `{"type":"rename","name":"Coche"}`; `rename(" ")` → false y no manda nada.
    - `cerrarSesionCierraYVacia` (Review Focus 3): tras `reset()`, el servidor ve el cierre y no hay más peticiones.
- [ ] **Step 2:** `source ~/Android/env.sh && cd android && ./gradlew testDebugUnitTest --tests '*devices*'` → FAIL.
- [ ] **Step 3:** Implementar.
- [ ] **Step 4:** `./gradlew testDebugUnitTest lintDebug assembleRelease assembleDebugAndroidTest` → BUILD SUCCESSFUL.
- [ ] **Step 5: Commit** `Android: conexión con el canal de dispositivos, solo en primer plano o sonando`.

### Task 7: Android — el servicio ejecuta las órdenes y publica lo que suena

**Files:**
- Create: `android/app/src/main/java/dev/nimex/omniplayer/devices/CommandRunner.kt`
- Modify: `playback/PlaybackService.kt`
- Test: `test/.../devices/CommandRunnerTest.kt`

**Interfaces:**
- Consumes: `DeviceExecutor`, `DeviceLink.publish/progress/setPlaying/executor`, `toDeviceState` (Tarea 6); `itemsFor`, `resolve`, `Player.restore`, `Player.snapshot` del servicio.
- Produces:
  - `interface CommandTarget { fun play(); fun pause(); fun next(); fun previous(); fun seekTo(ms: Long); fun playTracks(tracks: List<Track>, index: Int, shuffle: Boolean); fun setShuffle(on: Boolean); fun setRepeat(mode: String); fun setVolume(value: Float) }` y `fun runCommand(command: RemoteCommand, target: CommandTarget)` (volumen recortado a 0–1).
  - En `PlaybackService`: un `DeviceExecutor` + `CommandTarget` sobre el `ExoPlayer` (así lo ven la notificación, la pantalla de bloqueo y Android Auto): `next` → `seekToNextMediaItem()`, `previous` → `seekToPrevious()`, `playTracks` → el mismo camino que `onSetMediaItems` (`resolve` de `toRequestItem()`), `setRepeat` → `repeatToPlayer`, `setVolume` → `player.volume`. `takeover` → `itemsFor(playback)`, `player.restore(state, items)` y `play()` si `play`; `restorePaused` → igual sin `play()` y solo si `!player.playWhenReady`; `otherIsActive` → `pause()` si suena. `graph.devices.executor` se pone en `onCreate` (con `graph.devices.start()`) y se quita en `onDestroy`.
  - Publicar: en `onEvents` (cambio de canción, play/pausa, salto, aleatorio, repetición, cola, volumen), 300 ms después, `player.snapshot(device)?.toDeviceState(player.isPlaying, player.volume)` → `graph.devices.publish`, solo con `hasAccount()`; `progress` cada `PROGRESS_EVERY_MS` mientras suena; `graph.devices.setPlaying(player.isPlaying)` en `onIsPlayingChanged`. Sin red todo esto no hace nada (el link está cerrado).

- [ ] **Step 1: Pruebas que fallan.** `CommandRunnerTest` con un `CommandTarget` que apunta las llamadas: cada `RemoteCommand` llama a su método (`Seek(42_000)` → `seekTo(42000)`; `PlayQueue(dos, 1, true)` → `playTracks(dos, 1, true)`; `Repeat("one")` → `setRepeat("one")`; `Volume(1.7f)` → `setVolume(1f)`; `Prev` → `previous()`).
- [ ] **Step 2:** `./gradlew testDebugUnitTest --tests '*CommandRunnerTest'` → FAIL.
- [ ] **Step 3:** Implementar `CommandRunner.kt` y conectar el servicio.
- [ ] **Step 4:** `./gradlew testDebugUnitTest lintDebug assembleRelease assembleDebugAndroidTest` → BUILD SUCCESSFUL (siguen verdes `PlaybackSyncTest`, `PlayReporterTest` y `RestoreGuardTest`).
- [ ] **Step 5: Commit** `Android: el móvil obedece las órdenes de otros dispositivos (también en el coche)`.

### Task 8: Android — mandos, selector y «Escuchando en…»

**Files:**
- Create: `ui/RemoteAwareControls.kt`, `ui/player/DevicesSheet.kt`, `ui/player/RemoteBanner.kt`
- Modify: `ui/UiDeps.kt`, `ui/OmniAppUi.kt`, `ui/player/MiniPlayer.kt`, `ui/player/PlayerScreen.kt`, `ui/components/OmniIcons.kt` (`Speaker`, `Computer`, `Phone`), fakes que construyen `UiDeps` (`test/.../ui/Fakes.kt`, `test/.../ui/ScreensTest.kt`, `androidTest/.../TestSupport.kt`), `androidTest/.../FakeOmniServer.kt` (`/api/v1/devices/socket` → 404: el link reintenta sin romper nada)
- Test: `test/.../ui/RemoteAwareControlsTest.kt`, `test/.../ui/ScreensTest.kt`

**Interfaces:**
- Consumes: `RemoteLink`, `DevicesState`, `Command`, `playQueueCommand` (Tarea 6).
- Produces:
  - `class RemoteAwareControls(private val local: PlayerControls, private val link: RemoteLink, scope: CoroutineScope, private val clock: () -> Long = System::currentTimeMillis) : PlayerControls` — sin `remote`, todo va a `local`; con `remote`: `nowPlaying` sale del estado remoto (`track`, `isPlaying`, `durationMs` de la canción, `shuffle`, `repeatMode`, `hasNext`/`hasPrevious` por `index`/`length`), `positionMs()` avanza desde `receivedAt` como `positionNow` de la web, y `playQueue` → `playQueueCommand`, `togglePlay` → `Pause`/`Play`, `next`, `previous`, `seekTo` → `Seek`, `toggleShuffle` → `Shuffle(!on)`, `cycleRepeat` → `Repeat(<siguiente>)`. Más `fun setVolume(value: Float)` (solo con `remote`).
  - `UiDeps` gana `val devices: RemoteLink`; en `OmniRoot`, `player = RemoteAwareControls(connection, graph.devices, graph.appScope)` y `devices = graph.devices`.
  - `DevicesButton(modifier)`: `IconButton` con `OmniIcons.Speaker` y `contentDescription = "Dispositivos"`, solo con `status == OPEN` (sin red no aparece). `DevicesSheet(onDismiss)`: `ModalBottomSheet` con «Dispositivos» y una fila por dispositivo (icono `Computer` o `Phone`, nombre, «Este dispositivo» si es `selfId`); la activa en `OmniColors.Lilac`, con `OmniIcons.Speaker` y `Modifier.semantics { selected = true }`; pulsar otra fila → `deps.devices.transfer(id)` y se cierra; la fila propia lleva «Cambiar nombre», que abre un diálogo con el campo «Nombre del dispositivo» (máx. 60) y «Guardar» → `deps.devices.rename(name)`; si devuelve false, «Escribe un nombre de 1 a 60 caracteres.»; con una sola fila, el mismo texto de ayuda que la web.
  - `RemoteBanner(name: String)`: franja `OmniColors.Violet` con «Escuchando en $name».
  - `MiniPlayer`: con `remote`, la franja arriba y `DevicesButton` antes de ▶. `PlayerScreen`: la franja bajo «Reproduciendo», `DevicesButton` a la derecha de la cabecera (en el hueco de 48 dp) y, solo con `remote`, un `Slider` con `contentDescription = "Volumen"` que llama a `setVolume`.

- [ ] **Step 1: Pruebas que fallan.**
  - `RemoteAwareControlsTest` (`FakePlayerControls` y un `FakeRemoteLink` con `MutableStateFlow`): sin `remote`, `togglePlay`/`playQueue`/`next` llegan al local y no se manda nada; con `remote` sonando: `togglePlay()` → `Command.Pause`, `playQueue(tres, 2, false)` → `PlayQueue(ids, 2, false)` y el local no se llama, `seekTo(30_000)` → `Seek(30000)`, `toggleShuffle()` → `Shuffle(true)`, `cycleRepeat()` desde `REPEAT_MODE_OFF` → `Repeat("all")`; `nowPlaying.value.track` es la remota; `positionMs()` con 5000 recibido hace 2 s sonando → 7000; al quitar `remote`, `nowPlaying` vuelve a ser el local.
  - `ScreensTest`: `mandoADistancia` — `FakeRemoteLink` abierto, con «Chrome en Linux» activo y el propio («Xiaomi 14T»): el minirreproductor enseña «Escuchando en Chrome en Linux»; «Dispositivos» abre la hoja con «Dispositivos», «Este dispositivo» y «Chrome en Linux»; pulsar «Xiaomi 14T» llama a `transfer` con su id; «Cambiar nombre» → escribir «Coche» → «Guardar» llama a `rename("Coche")`; captura `android-dispositivos.png`. `sinConexionNoHayDispositivos` — `status = OFF`: no hay nodo «Dispositivos» ni franja.
- [ ] **Step 2:** `./gradlew testDebugUnitTest --tests '*RemoteAwareControlsTest' --tests '*ScreensTest'` → FAIL.
- [ ] **Step 3:** Implementar.
- [ ] **Step 4:** `./gradlew testDebugUnitTest lintDebug assembleRelease assembleDebugAndroidTest` → BUILD SUCCESSFUL. Si hay un emulador arrancado (`adb devices` enseña solo `emulator-…`), además `./gradlew connectedDebugAndroidTest` → verde; nunca con el móvil conectado.
- [ ] **Step 5: Commit** `Android: selector de dispositivos y mando a distancia`.

### Task 9: Cierre — todo verde y README

**Files:**
- Modify: `README.md` (una línea en «Qué hace»: **Dispositivos** (fase 7), suena un equipo por cuenta (las pestañas de un navegador cuentan como uno) y los demás hacen de mando, con selector para pasar la música y cambiar el nombre del equipo; y en «Despliegue», que nginx ya pasa el WebSocket de `/api/v1/devices/socket` y que Cloudflare y Traefik no necesitan nada)

- [ ] **Step 1:** `pnpm typecheck && pnpm lint && pnpm test && pnpm test:e2e` → verde; `fuser -k 4310/tcp 4311/tcp 4312/tcp`.
- [ ] **Step 2:** `source ~/Android/env.sh && cd android && ./gradlew testDebugUnitTest lintDebug assembleRelease assembleDebugAndroidTest` → BUILD SUCCESSFUL.
- [ ] **Step 3:** `git grep -niE '1db954|1ed760|spotify' -- src android/app/src server` → sin resultados.
- [ ] **Step 4: Commit** `README: dispositivos y mando a distancia`.
