# Fase 6: perfil y listas públicas — plan de construcción

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Perfil propio y ajeno (foto o inicial, nombre, listas públicas; en el tuyo, lo más escuchado del mes y la cuenta), editar nombre y foto, listas públicas que otros abren y guardan en su biblioteca, y búsqueda de personas y listas, en la web y en la app de Android.

**Architecture:** En el servidor, migración 7 (`users.avatar_updated_at`, `playlists.is_public`, tabla `saved_playlists`), un módulo nuevo `server/profile/routes.ts` (perfil, foto y perfiles ajenos), las listas se leen por `GET /playlists/{id}` (propia o pública ajena) y `Playlist` gana `owner`, `isPublic` y `saved`. La foto se recorta y reduce con el ffmpeg de siempre y se guarda en `DATA_DIR/avatars/<userId>.jpg`. Web y app consumen los mismos endpoints; la app lee cualquier lista por `GET /playlists/{id}`, así descargas y Android Auto sirven igual para las listas guardadas.

**Tech Stack:** Servidor Hono + `node:sqlite` + ffmpeg, vitest. Web React 19 + TanStack Query + React Router 7 + Tailwind 4, Playwright. Android Kotlin 2.1, Compose + Material 3, Room (KSP), OkHttp + kotlinx.serialization, Coil 3; pruebas JUnit 4, Robolectric, MockWebServer.

**Spec:** `docs/superpowers/specs/2026-12-24-fase6-perfil-design.md`

## Global Constraints

- Rama `fase-1-web`; nada de cambiar de rama, stash ni reset. Cada commit añade solo los archivos de su tarea (`git add <rutas>`), mensaje en español como el `git log` y con la línea final `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.
- Toda la interfaz en español, en minúscula salvo la primera letra («Editar perfil», «Listas públicas», «Guardar en tu biblioteca»).
- OmniPlayer mantiene su violeta (`bg-brand` / `OmniGradient`, lila `#c4a5ff`, violeta `#8b5cf6` → orquídea `#d946ef`). Nada verde ni marca de Spotify.
- Nunca se tocan los archivos de música ni sus etiquetas. La foto va a `DATA_DIR/avatars/`, nunca a `MUSIC_DIR`.
- Lo que no es tuyo y no es público responde **404** («No existe esa lista.», «No existe esa persona.»), igual que ahora. Todo exige sesión.
- Un usuario desactivado no aparece en ninguna parte: perfil, foto, búsqueda, listas públicas (ni abiertas por enlace ni guardadas por otros).
- Todas las listas empiezan privadas (`is_public` 0), también las de antes de esta fase.
- Lo más escuchado, me gusta e historial siguen siendo privados: solo salen en tu propio perfil, con la nota «Solo lo ves tú».
- El correo solo lo cambia un administrador; cada uno edita su nombre (1–80 caracteres) y su foto.
- Foto: JPEG, PNG, WebP o GIF; como mucho 10 MB; se guarda cuadrada de 512 px en JPEG.
- Las pruebas no salen a internet ni tocan el servidor de casa. Las pruebas instrumentadas de Android, solo en el emulador, nunca en el móvil.
- Desplegar no forma parte de este plan (necesita permiso de Nimex aparte; antes, copia de la base de datos).
- Comprobaciones del servidor y la web: `pnpm typecheck`, `pnpm lint`, `pnpm test`, `pnpm test:e2e` (después `fuser -k 4310/tcp 4311/tcp 4312/tcp`). Cada ruta nueva va también en `api/openapi.yaml` (lo exige `tests/server/openapi.test.ts`).
- Comprobaciones de la app: `source ~/Android/env.sh && cd android && ./gradlew testDebugUnitTest lintDebug assembleRelease assembleDebugAndroidTest`.

## Review Focus

1. **El dueño de una lista guardada por otros la hace privada, la borra o su cuenta se desactiva** → desaparece de la biblioteca de los demás, abrirla da 404 y en la app la descarga se quita en la siguiente sincronización. Pruebas en las Tareas 2, 5 y 8.
2. **Subir algo que no es una foto** (un PDF con extensión `.jpg`, una lista `m3u8`, 11 MB) → 400/413 con mensaje claro, la foto anterior sigue igual y no quedan temporales en `avatars/`. Prueba en la Tarea 1.
3. **Otro usuario intenta cambiar una lista pública ajena** (renombrar, hacerla privada, añadir, quitar, reordenar, borrar) → 404 como ahora; la web y la app no enseñan esos controles. Pruebas en las Tareas 2, 5 y 8.
4. **Cerrar sesión en la app sin red**, ahora que «Tu cuenta» se va de Descargas al perfil → el perfil abre sin red con el nombre guardado y «Cerrar sesión» funciona. Prueba en la Tarea 7.
5. **Buscar un nombre sin tildes o con otra capitalización** («alvaro» encuentra a «Álvaro», «ruta» encuentra «Ruta del Cantábrico») y una búsqueda solo de signos («!!») → personas y listas salen igual que las canciones, sin error 500. Prueba en la Tarea 3.

## Mapa de archivos

| Archivo | Qué hace |
|---|---|
| `server/db.ts` | Migración 7; `UserRow.avatar_updated_at`; exporta `MIGRATIONS` para la prueba de migración |
| `server/config.ts` | `avatarDir` (= `DATA_DIR/avatars`) |
| `server/ffmpeg.ts` | `imageFormat(bytes)` y `makeAvatar(bytes, dest)` |
| `server/fold.ts` (nuevo) | `fold(text)`: minúsculas y sin tildes, para buscar personas y listas |
| `server/profile/routes.ts` (nuevo) | `/me/profile`, `/me/avatar`, `/users/{id}`, `/users/{id}/avatar` |
| `server/me/playlists.ts` (nuevo) | Filas, resumen y detalle de listas vistas por alguien (`owner`, `isPublic`, `saved`) |
| `server/me/routes.ts` | `PATCH` con `isPublic`, `GET /playlists/{id}`, listas guardadas |
| `server/library/routes.ts` | `/search` con `people` y `playlists` |
| `server/auth.ts`, `server/admin/routes.ts` | `avatarVersion` en el usuario; borrar la cuenta borra su foto |
| `src/api/types.ts`, `src/api/client.ts` | Tipos compartidos y `avatarUrl` |
| `src/ui/Avatar.tsx` (nuevo) | Foto o inicial en círculo |
| `src/library/profile.ts`, `src/library/ProfilePage.tsx`, `src/library/EditProfileDialog.tsx` (nuevos) | Datos y páginas de perfil |
| `src/library/PlaylistPage.tsx`, `mine.ts`, `LibraryList.tsx`, `SearchPage.tsx`, `Cards.tsx` | Listas propias/ajenas, guardadas y búsqueda |
| `android/.../api/*` | Modelos y llamadas nuevas |
| `android/.../data/*` | Room 3: `collections.ownerName` |
| `android/.../ui/profile/*` (nuevo) | Perfil propio y ajeno |
| `android/.../ui/components/Avatar.kt` (nuevo) | Foto o inicial en círculo |

---

### Task 1: Servidor — migración 7, perfil y foto

**Files:**
- Modify: `server/db.ts`, `server/config.ts`, `server/ffmpeg.ts`, `server/auth.ts`, `server/admin/routes.ts`, `server/app.ts`, `src/api/types.ts`, `api/openapi.yaml`, `tests/server/db.test.ts`, `tests/server/auth.test.ts` (si compara `/auth/me` con `toEqual`)
- Create: `server/profile/routes.ts`
- Test: `tests/server/profile.test.ts`, `tests/server/db.test.ts`

**Interfaces:**
- Produces:
  - Migración 7 (exactamente):
    ```sql
    ALTER TABLE users ADD COLUMN avatar_updated_at INTEGER;
    ALTER TABLE playlists ADD COLUMN is_public INTEGER NOT NULL DEFAULT 0;
    CREATE TABLE saved_playlists (
      user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
      playlist_id TEXT NOT NULL REFERENCES playlists(id) ON DELETE CASCADE,
      saved_at INTEGER NOT NULL,
      PRIMARY KEY (user_id, playlist_id)
    );
    CREATE INDEX saved_playlists_list ON saved_playlists(playlist_id);
    CREATE INDEX playlists_public ON playlists(is_public) WHERE is_public = 1;
    ```
  - `export const MIGRATIONS` en `server/db.ts` (hoy es `const`).
  - `Config.avatarDir: string` (`sub('avatars')`).
  - `server/ffmpeg.ts`: `imageFormat(bytes: Uint8Array): 'jpeg_pipe' | 'png_pipe' | 'webp_pipe' | 'gif' | null` (por los bytes mágicos `FF D8 FF`, `89 50 4E 47`, `RIFF….WEBP`, `GIF8`); `makeAvatar(bytes: Uint8Array, dest: string, size = 512): Promise<void>` — ffmpeg con `-protocol_whitelist pipe -f <formato> -i pipe:0`, el mismo `scale…increase,crop` que `makeThumbnail`, `-frames:v 1 -q:v 3 -f mjpeg`, tiempo máximo 30 s.
  - Tipos en `src/api/types.ts`:
    ```ts
    export interface User { id: string; email: string; name: string; role: 'admin' | 'user'; avatarVersion: number | null }
    export interface Person { id: string; name: string; avatarVersion: number | null }
    export interface MyProfile extends Person { email: string; publicPlaylistCount: number; playsThisMonth: number }
    export interface UserProfile extends Person { publicPlaylistCount: number; playlists: Playlist[] }
    ```
    `avatarVersion` = `users.avatar_updated_at` (ms) o `null` sin foto. `PublicUser` en `server/auth.ts` gana `avatarVersion` y `toPublic` lo rellena (así lo llevan `/auth/me`, el login y `/admin/users`).
  - Endpoints (todos con `requireUser`):
    - `GET /me/profile` → `200 { profile: MyProfile }`. `playsThisMonth` = escuchas propias con `COUNTED` (de `server/recs/data.ts`) en los últimos 30 días; `publicPlaylistCount` = listas propias con `is_public = 1`.
    - `PATCH /me/profile` `{ name: string }` (1–80, recortado) → `200 { profile }`.
    - `PUT /me/avatar` cuerpo binario, `content-type: image/*` → `200 { profile }`. Más de 10 MB (cabecera `content-length` o bytes leídos) → `413 «La foto no puede pasar de 10 MB.»`; tipo no `image/*` o `imageFormat` null → `400 «Usa una foto JPEG, PNG, WebP o GIF.»`; ffmpeg falla → `400 «No se ha podido leer la foto.»`. Escribe `<avatarDir>/<userId>.<aleatorio>.tmp`, lo renombra a `<userId>.jpg` y entonces pone `avatar_updated_at = now()`; si falla, borra el temporal y no toca nada más.
    - `DELETE /me/avatar` → `200 { profile }`; borra el archivo enseguida y pone `avatar_updated_at = NULL`.
    - `GET /users/{id}` → `200 { profile: UserProfile }` con sus listas públicas (orden `updated_at DESC`); 404 «No existe esa persona.» si no existe o está desactivado. En esta tarea `playlists` es `[]` (la Tarea 2 la rellena); `publicPlaylistCount` ya cuenta `is_public = 1`.
    - `GET /users/{id}/avatar` → `image/jpeg`, `cache-control: private, max-age=31536000, immutable` (el cliente pide `?v=<avatarVersion>`); 404 «No hay foto.» sin foto o con la cuenta desactivada.
  - `DELETE /admin/users/{id}` borra también `<avatarDir>/<id>.jpg` (sin error si no existe).

- [ ] **Step 1: Pruebas que fallan.** En `tests/server/db.test.ts`: la versión pasa a 7; `'saved_playlists'` en la lista de tablas; `'loadConfig crea el árbol'` incluye `'avatars'`; nueva `'las listas de antes de la migración 7 siguen privadas'`: con `new DatabaseSync(path)` aplicar `MIGRATIONS.slice(0, 6)` y `PRAGMA user_version = 6`, insertar un usuario y una lista, cerrar, `openDatabase(path)` → `user_version` 7 y `SELECT is_public FROM playlists` = `{ is_public: 0 }`. En `tests/server/profile.test.ts` (fotos de prueba hechas con `execFileSync('ffmpeg', … 'color=c=purple:s=900x600' …)` a PNG y a JPEG, como en `tests/server/tag.test.ts`):
  - `'mi perfil: nombre, correo, sin foto, contadores'` → `{ name: 'u1', email: 'u1@test', avatarVersion: null, publicPlaylistCount: 0, playsThisMonth: 0 }`; tras insertar 2 escuchas de 40 s de hoy, 1 de 10 s y 1 de hace 40 días → `playsThisMonth` 2.
  - `'cambiar el nombre'`: `PATCH { name: '  Lucía ' }` → `name` `'Lucía'` y `/auth/me` también; `''` y 81 caracteres → 400.
  - `'subir una foto la deja cuadrada de 512 px en DATA_DIR/avatars'`: PUT del PNG 900×600 → `avatarVersion` numérico; existe `<avatarDir>/<id>.jpg`; `ffprobe` da 512×512; `GET /users/<id>/avatar` → 200, `image/jpeg`, `cache-control` con `immutable`; en `MUSIC_DIR` no hay archivos nuevos.
  - `'cambiar la foto sube la versión; quitarla borra el archivo'`: segundo PUT (JPEG) con `now` adelantado → `avatarVersion` mayor; DELETE → `avatarVersion` null, el archivo no existe, el GET da 404.
  - `'lo que no es una foto se rechaza y la anterior se queda'` (Review Focus 2): con foto puesta, PUT de `'%PDF-1.4…'` con `content-type: image/jpeg` → 400; PUT de `'#EXTM3U\n#EXT-X-…'` → 400; PUT con `content-type: text/plain` → 400; 11 MB de ceros con cabecera `FF D8 FF` → 413; después `avatarVersion` igual que antes y en `avatars/` solo `<id>.jpg` (ningún `.tmp`).
  - `'el perfil de otra persona: sin correo ni escuchas'`: `GET /users/<otro>` → claves exactamente `['avatarVersion', 'id', 'name', 'playlists', 'publicPlaylistCount']`.
  - `'una cuenta desactivada no existe'`: desactivar al otro (`UPDATE users SET disabled = 1`) → `GET /users/<otro>` y `/users/<otro>/avatar` → 404; id inventado → 404; sin sesión → 401.
  - `'borrar la cuenta borra su foto'`: admin `DELETE /admin/users/<id>` → el archivo ya no existe.
- [ ] **Step 2:** `pnpm test tests/server/profile.test.ts tests/server/db.test.ts` → FAIL (no existe `/me/profile`, versión 6).
- [ ] **Step 3:** Implementar la migración, `avatarDir`, `imageFormat`/`makeAvatar`, `toPublic` con `avatarVersion` (y `avatar_updated_at: null` en el `UserRow` de la invitación), `profileRoutes(db: DatabaseSync, config: Config, auth: Auth, now: () => number): Hono<AppEnv>` en `server/profile/routes.ts` montado en `server/app.ts`, el borrado de la foto en el admin y los cuatro caminos en `api/openapi.yaml` (cuerpo `image/*` binario en `PUT /me/avatar`).
- [ ] **Step 4:** `pnpm test`, `pnpm typecheck`, `pnpm lint` → todo verde.
- [ ] **Step 5: Commit** `Perfil: nombre y foto de cada usuario (migración 7)`.

### Task 2: Servidor — listas públicas y guardadas

**Files:**
- Create: `server/me/playlists.ts`
- Modify: `server/me/routes.ts`, `server/profile/routes.ts`, `src/api/types.ts`, `api/openapi.yaml`
- Test: `tests/server/public-playlists.test.ts`, `tests/server/me.test.ts` (los `toMatchObject` de listas siguen valiendo; añade `isPublic: false` donde se crea)

**Interfaces:**
- Consumes: migración 7, `profileRoutes` (Tarea 1).
- Produces:
  - Tipos:
    ```ts
    export interface PlaylistOwner { id: string; name: string }
    export interface Playlist { /* lo de antes */ owner: PlaylistOwner; isPublic: boolean; saved: boolean }
    ```
    `saved` es desde el punto de vista de quien pregunta (siempre `false` en las propias).
  - `server/me/playlists.ts`:
    ```ts
    export interface PlaylistRow { id: string; user_id: string; owner_name: string; name: string; is_public: number; created_at: number; updated_at: number }
    export function playlistStore(db: DatabaseSync): {
      summary(p: PlaylistRow, viewerId: string): Playlist;
      detail(p: PlaylistRow, viewerId: string): PlaylistDetail;
      own(viewerId: string, id: string): PlaylistRow;        // 404 si no es suya
      readable(viewerId: string, id: string): PlaylistRow;   // suya, o pública con dueño activo; si no, 404
      publicOf(ownerId: string): PlaylistRow[];              // updated_at DESC
      savedBy(userId: string): PlaylistRow[];                // públicas, dueño activo, saved_at DESC
      allPublic(): PlaylistRow[];                            // públicas con dueño activo (para buscar)
    }
    ```
    `server/me/routes.ts` usa este módulo en lugar de sus `summary`/`own`/`detail` actuales.
  - Endpoints:
    - `PATCH /me/playlists/{id}` acepta `{ name?: string; isPublic?: boolean }` (al menos uno; si no, 400 «Indica el nombre o si es pública.»). Pasar a privada borra sus filas de `saved_playlists`. Cambiar solo `isPublic` no toca `updated_at`. → `{ playlist: Playlist }`.
    - `GET /playlists/{id}` → `{ playlist: PlaylistDetail }` vía `readable`; 404 «No existe esa lista.».
    - `GET /me/saved-playlists` → `{ items: Playlist[] }` vía `savedBy`.
    - `PUT /me/saved-playlists/{id}` → 204 (idempotente). Lista propia → 400 «Tu propia lista ya está en tu biblioteca.»; no legible → 404.
    - `DELETE /me/saved-playlists/{id}` → 204 siempre.
    - `GET /me/playlists` sigue devolviendo **solo las propias** (lo usa «Añadir a lista»). El resto de `/me/playlists/*` sigue con `own` (lo ajeno, 404).
  - `GET /users/{id}`: `playlists` = `publicOf(id)` resumidas para quien pregunta; `publicPlaylistCount` = su número. `GET /me/profile` igual con las propias.

- [ ] **Step 1: Pruebas que fallan** en `tests/server/public-playlists.test.ts` (dos usuarios `ana` y `beto`, la biblioteca de `me.test.ts` en pequeño):
  - `'una lista nueva es privada y lleva su dueño'`: POST → `{ isPublic: false, saved: false, owner: { id: ana.id, name: 'u1' } }`.
  - `'una lista privada ajena no existe'`: `GET /playlists/<de ana>` con beto → 404; con ana → 200.
  - `'hacerla pública: la ve y la guarda otro, y sale en su perfil'`: ana `PATCH { isPublic: true }` → `isPublic: true`; beto `GET /playlists/<id>` → 200 con `entries`; `GET /users/<ana>` → `publicPlaylistCount` 1 y la lista; beto `PUT /me/saved-playlists/<id>` → 204 (dos veces, una fila); `GET /me/saved-playlists` → `[{ id, saved: true, owner: { name: 'u1' } }]`; `GET /me/playlists` de beto sigue vacío.
  - `'siempre el contenido actual'`: ana añade una canción → beto ve `trackCount` nuevo en `/me/saved-playlists`.
  - `'no puedo guardar la mía'`: ana `PUT /me/saved-playlists/<suya>` → 400.
  - `'nadie más la cambia'` (Review Focus 3): beto, sobre la lista pública de ana: `PATCH` nombre, `PATCH { isPublic: false }`, `POST …/tracks`, `DELETE …/entries/<e>`, `PUT …/order`, `DELETE` → todos 404; la lista sigue igual.
  - `'vuelve a privada: desaparece de las bibliotecas'` (Review Focus 1): ana `PATCH { isPublic: false }` → `/me/saved-playlists` de beto `[]`, `GET /playlists/<id>` 404, `SELECT count(*) FROM saved_playlists` 0; volver a hacerla pública no la devuelve a beto.
  - `'borrada: desaparece'`: guardar, ana `DELETE` → fila de `saved_playlists` borrada en cascada; borrar la cuenta de beto también borra las suyas.
  - `'dueño desactivado: invisible'` (Review Focus 1): beto la tiene guardada; `disabled = 1` en ana → `/me/saved-playlists` `[]`, `GET /playlists/<id>` 404, `PUT /me/saved-playlists/<id>` 404; reactivar → vuelve a salir.
  - `'PATCH vacío'` → 400.
- [ ] **Step 2:** `pnpm test tests/server/public-playlists.test.ts tests/server/me.test.ts` → FAIL.
- [ ] **Step 3:** Implementar `playlistStore` (una consulta con `JOIN users u ON u.id = p.user_id`, `u.disabled = 0` en `readable`/`savedBy`/`publicOf`/`allPublic`; `saved` con `EXISTS` sobre `saved_playlists`), las rutas nuevas y su documentación en `api/openapi.yaml`.
- [ ] **Step 4:** `pnpm test`, `pnpm typecheck`, `pnpm lint` → verde.
- [ ] **Step 5: Commit** `Listas públicas: se ven en el perfil y otros las guardan`.

### Task 3: Servidor — buscar personas y listas

**Files:**
- Create: `server/fold.ts`
- Modify: `server/library/routes.ts`, `src/api/types.ts`, `api/openapi.yaml`
- Test: `tests/server/search-people.test.ts`

**Interfaces:**
- Consumes: `playlistStore(db).allPublic()` y `.summary()` (Tarea 2), `Person` (Tarea 1).
- Produces:
  - `fold(text: string): string` — `normalize('NFD')`, sin `\p{Mn}`, minúsculas.
  - `SearchResult` gana `people: Person[]` y `playlists: Playlist[]` (como mucho 20 cada uno). Personas: usuarios activos cuyo `fold(name)` contiene `fold(q)`, ordenados por nombre (también tú). Listas: las de `allPublic()` cuyo `fold(name)` contiene `fold(q)`, `updated_at DESC`, resumidas para quien busca. Se calculan con el texto recortado, aunque `ftsQuery` lo deje vacío; con el texto en blanco, todo vacío.

- [ ] **Step 1: Pruebas que fallan** (usuarios «Álvaro» y «Beatriz», y «Desactivada» con `disabled = 1`; listas públicas «Ruta del Cantábrico» de Álvaro y privada «Ruta secreta» de Beatriz):
  - `'personas sin tildes ni mayúsculas'` (Review Focus 5): `?q=alvaro` → `people` = `[{ id, name: 'Álvaro', avatarVersion: null }]` (sin correo).
  - `'solo listas públicas'`: `?q=ruta` desde Beatriz → `playlists` solo «Ruta del Cantábrico» con `owner.name` 'Álvaro'.
  - `'desactivados, ni ellos ni sus listas'`: `?q=desact` → `people` `[]`; desactivar a Álvaro → `?q=ruta` sin listas.
  - `'solo signos no rompe'`: `?q=!!` → 200 y las cinco claves presentes; `?q=` → todo `[]`.
  - Las pruebas de `/search` de `tests/server/library.test.ts` siguen pasando.
- [ ] **Step 2:** `pnpm test tests/server/search-people.test.ts` → FAIL.
- [ ] **Step 3:** Implementar y documentar `people` y `playlists` en el esquema `SearchResult` de `api/openapi.yaml`.
- [ ] **Step 4:** `pnpm test`, `pnpm typecheck`, `pnpm lint` → verde.
- [ ] **Step 5: Commit** `Buscar: también personas y listas públicas`.

### Task 4: Web — tu perfil y el de otros

**Files:**
- Create: `src/ui/Avatar.tsx`, `src/library/profile.ts`, `src/library/ProfilePage.tsx`, `src/library/EditProfileDialog.tsx`, `tests/web/profile-format.test.ts`, `tests/e2e/profile.spec.ts`
- Modify: `src/api/client.ts`, `src/ui/format.ts`, `src/App.tsx`, `src/ui/TopBar.tsx`, `src/ui/Layout.tsx`, `src/library/Cards.tsx`, `tests/e2e/helpers.ts`

**Interfaces:**
- Consumes: `/me/profile`, `/me/avatar`, `/users/{id}`, `/users/{id}/avatar`, `/me/top/*?range=30d`, tipos de las Tareas 1–2.
- Produces:
  - `avatarUrl(userId: string, version: number): string` → `/api/v1/users/${userId}/avatar?v=${version}` (en `client.ts`).
  - `profileLine(publicCount: number, playsThisMonth?: number): string` en `src/ui/format.ts`: `'1 lista pública · 1 escucha este mes'`, `'2 listas públicas · 0 escuchas este mes'`, sin el segundo argumento `'0 listas públicas'`.
  - `<Avatar person={Person} className? />`: `<img alt="">` con `avatarUrl` si hay `avatarVersion`; si no, la inicial en mayúscula sobre `bg-brand`.
  - `profile.ts`: `useMyProfile()` (clave `['me', 'profile']`), `useUserProfile(id)` (clave `['users', id]`), `useProfileActions(): { rename(name: string): Promise<void>; uploadAvatar(file: File): Promise<void>; removeAvatar(): Promise<void> }`. Cada acción guarda el perfil devuelto en `['me', 'profile']` y actualiza `ME_KEY` con `setQueryData` (nombre y `avatarVersion`; **no** `invalidateQueries(ME_KEY)`, que arrastraría todo lo de `['me', …]`). `uploadAvatar` rechaza en el navegador más de 10 MB con «La foto no puede pasar de 10 MB.» y manda el archivo tal cual con su `content-type`.
  - `PersonCard({ person, to })` en `Cards.tsx` (círculo, nombre, «Perfil»); la usa la Tarea 5.
  - Rutas: `perfil` → `MyProfilePage`; `perfil/:id` → `UserProfilePage` (si `id` es el tuyo, `<Navigate to="/perfil" replace />`).
  - `MyProfilePage`: cabecera con `Avatar`, la palabra «Perfil», `<h1>` con el nombre, `profileLine(publicPlaylistCount, playsThisMonth)`, botón «Editar perfil»; `Shelf` «Tus artistas más escuchados este mes» y lista «Tus canciones más escuchadas este mes» (con `useTopArtists('30d')` / `useTopTracks('30d')`, como mucho 10), cada una con la nota «Solo lo ves tú»; «Listas públicas» (las suyas, o «Aún no tienes listas públicas.»); «Cuenta»: correo, servidor (`window.location.host`) y botón «Cerrar sesión».
  - `UserProfilePage`: `Avatar`, «Perfil», nombre, `profileLine(publicPlaylistCount)` y sus listas públicas. Nada más.
  - `EditProfileDialog`: campo «Nombre» (máx. 80), botón «Subir foto» / «Cambiar foto» (input de archivo `accept="image/jpeg,image/png,image/webp,image/gif"`, se sube al elegirla), «Quitar foto» si hay, y «Guardar» para el nombre.
  - `TopBar`: el círculo pasa a `<Link to="/perfil" aria-label="Tu perfil">` con `<Avatar>`; el botón de salir se queda. `Layout` (móvil): el botón de salir de la cabecera se sustituye por el mismo enlace «Tu perfil» con `<Avatar>` (salir queda en «Cuenta» del perfil).
  - `tests/e2e/helpers.ts`: `createUser(email: string, name: string, password = 'pass-123456'): string` (inserta con `hashPasswordSync` en `E2E_DB`; devuelve el id) y `loginAs(browser: Browser, email: string, password?: string): Promise<Page>` (contexto nuevo).

- [ ] **Step 1: Pruebas que fallan.** `tests/web/profile-format.test.ts` con los tres casos de `profileLine`. `tests/e2e/profile.spec.ts`:
  - `'el círculo abre tu perfil; editar nombre y foto'`: clic en «Tu perfil» → `heading` nivel 1 con el nombre del admin y el texto «Perfil»; «Editar perfil» → cambiar a «Nimex Pruebas», «Guardar» → el `h1` y el `title` del círculo cambian; subir un PNG creado con ffmpeg en `tmpdir()` → el círculo de la barra tiene un `img`; «Quitar foto» → vuelve la inicial.
  - `'lo más escuchado del mes solo lo ves tú'`: insertar con `db()` una escucha del admin de «Papercut» (`ms_played` 40000, `started_at` ahora, `client` 'web'), recargar el perfil → «Tus canciones más escuchadas este mes» contiene «Papercut» y se ve «Solo lo ves tú»; la línea cumple `/\d+ escuchas? este mes/` (otras pruebas E2E del mismo arranque también dejan escuchas, así que no se compara el número).
  - `'el perfil de otra persona no enseña lo suyo'`: `createUser('carmen@test', 'Carmen')`; `page.goto('/perfil/<id>')` → «Carmen», «0 listas públicas», y **no** salen «Solo lo ves tú», «Cuenta» ni «Editar perfil».
  - `'cerrar sesión desde el perfil en el móvil'`: `page.setViewportSize({ width: 390, height: 844 })`, enlace «Tu perfil» de la cabecera → «Cerrar sesión» → `/entrar`.
- [ ] **Step 2:** `pnpm test tests/web/profile-format.test.ts` → FAIL; `pnpm test:e2e tests/e2e/profile.spec.ts` → FAIL; `fuser -k 4310/tcp 4311/tcp 4312/tcp`.
- [ ] **Step 3:** Implementar.
- [ ] **Step 4:** `pnpm typecheck && pnpm lint && pnpm test && pnpm test:e2e` → verde; `fuser -k 4310/tcp 4311/tcp 4312/tcp`.
- [ ] **Step 5: Commit** `Web: tu perfil y el de otros, con nombre y foto`.

### Task 5: Web — listas públicas, guardadas y búsqueda

**Files:**
- Modify: `src/library/mine.ts`, `src/library/PlaylistPage.tsx`, `src/library/LibraryList.tsx`, `src/library/SearchPage.tsx`, `src/library/Cards.tsx`, `src/library/ProfilePage.tsx`
- Create: `tests/e2e/public-lists.spec.ts`

**Interfaces:**
- Consumes: endpoints de las Tareas 2–3; `PersonCard`, `Avatar`, `createUser`, `loginAs` (Tarea 4).
- Produces:
  - `mine.ts`: `usePlaylist(id)` pasa a `GET /playlists/${id}` (misma clave `['me', 'playlists', id]`); `useSavedPlaylists()` (clave `['me', 'saved-playlists']`, `/me/saved-playlists`); en `usePlaylistActions()`, `setPublic(id: string, isPublic: boolean): Promise<void>` (toast «Ahora la lista es pública» / «Ahora la lista es privada»), `save(p: Playlist)` y `unsave(p: Playlist)` (toasts «Guardada en tu biblioteca» / «Quitada de tu biblioteca»); todas refrescan la lista, `PLAYLISTS` y `['me', 'saved-playlists']`.
  - `PlaylistCard({ playlist, showOwner? })` en `Cards.tsx` (mosaico `PlaylistCover`, nombre, «de <nombre>» si `showOwner`); enlaza a `/listas/{id}`.
  - `PlaylistPage`, si `p.owner.id === user.id`: igual que ahora, el nombre de la cabecera es `p.owner.name` enlazado a `/perfil`, y junto a «Reproducir» un interruptor `role="switch"` «Pública» (`aria-checked`). Encenderlo abre `ConfirmDialog` título «¿Hacer pública esta lista?», mensaje «La verán todas las personas de este servidor.», botón «Hacer pública»; apagarlo, sin confirmar.
  - `PlaylistPage`, si es ajena: cabecera «de <owner.name>» con enlace a `/perfil/{owner.id}`; «Reproducir», aleatorio y un botón «Guardar en tu biblioteca» / «Quitar de tu biblioteca» (`aria-pressed={p.saved}`); sin menú «⋯», y `TrackList` **sin** la prop `playlist` (no quitar ni reordenar).
  - `LibraryList`: tras tus listas, las guardadas con `sub` «Lista • de <nombre>».
  - `SearchPage`: con el ámbito «Todo» o «Tu biblioteca», estantes «Personas» (`PersonCard`, a `/perfil/{id}` o `/perfil` si eres tú) y «Listas» (`PlaylistCard showOwner`) cuando hay resultados.
  - `MyProfilePage` / `UserProfilePage`: «Listas públicas» con `PlaylistCard`.

- [ ] **Step 1: Pruebas que fallan** en `tests/e2e/public-lists.spec.ts` (admin y `createUser('dani@test', 'Dani')`):
  - `'hacer pública una lista avisa y sale en tu perfil'`: admin crea una lista y añade «Papercut»; el interruptor «Pública» → diálogo con «La verán todas las personas de este servidor.» → «Hacer pública» → `aria-checked="true"`; en `/perfil` sale la lista y «1 lista pública».
  - `'otra persona la encuentra, la escucha y la guarda'`: Dani busca el nombre del admin → estante «Personas» → su perfil → la lista → cabecera «de <admin>», no hay interruptor «Pública» ni «Más opciones de la lista»; los botones «Más opciones de Papercut» no ofrecen «Quitar de esta lista»; «Guardar en tu biblioteca» → `aria-pressed="true"` y en «Tu biblioteca» sale con «de <admin>». Buscar el nombre de la lista → estante «Listas» la enseña.
  - `'si vuelve a ser privada, desaparece'` (Review Focus 1): admin apaga «Pública»; Dani recarga → no está en «Tu biblioteca» y `page.goto('/listas/<id>')` muestra «No existe esa lista.».
  - Las pruebas de `tests/e2e/mine.spec.ts` siguen pasando (la cabecera de una lista propia sigue diciendo el nombre del dueño).
- [ ] **Step 2:** `pnpm test:e2e tests/e2e/public-lists.spec.ts` → FAIL; `fuser -k 4310/tcp 4311/tcp 4312/tcp`.
- [ ] **Step 3:** Implementar.
- [ ] **Step 4:** `pnpm typecheck && pnpm lint && pnpm test && pnpm test:e2e` → verde; `fuser -k 4310/tcp 4311/tcp 4312/tcp`.
- [ ] **Step 5: Commit** `Web: listas públicas, guardar las de otros y buscar personas y listas`.

### Task 6: Android — API, modelos y Room 3

**Files:**
- Modify: `android/app/src/main/java/dev/nimex/omniplayer/api/{Models.kt,LibraryApi.kt,OmniApi.kt}`, `data/{Entities.kt,OmniDatabase.kt,OfflineLibrary.kt}`, `downloads/Downloads.kt` (`mark`), `session/{SessionStore.kt,SessionRepository.kt}`, fakes que implementan `LibraryApi` o sirven `/me/playlists/pl1` (`test/.../ui/Fakes.kt`, `test/.../ui/ScreensTest.kt` `SampleLibrary`, `test/.../auto/AutoFakes.kt`, `test/.../downloads/DownloadsTest.kt`, `androidTest/.../FakeOmniServer.kt`)
- Create: `android/app/schemas/dev.nimex.omniplayer.data.OmniDatabase/3.json` (lo genera KSP)
- Test: `test/.../api/OmniApiTest.kt`, `test/.../data/MigrationTest.kt`, `test/.../session/SessionRepositoryTest.kt`

**Interfaces:**
- Consumes: contrato de las Tareas 1–3.
- Produces:
  - Modelos (`@Serializable`, campos nuevos con valor por defecto para que los fakes posicionales sigan compilando):
    ```kotlin
    data class User(val id: String, val email: String, val name: String, val role: String, val avatarVersion: Long? = null)
    data class Person(val id: String, val name: String, val avatarVersion: Long? = null)
    data class PlaylistOwner(val id: String, val name: String)
    // Playlist y PlaylistDetail, al final: val owner: PlaylistOwner? = null, val isPublic: Boolean = false, val saved: Boolean = false
    data class MyProfile(val id: String, val name: String, val email: String, val avatarVersion: Long? = null, val publicPlaylistCount: Int, val playsThisMonth: Int)
    data class UserProfile(val id: String, val name: String, val avatarVersion: Long? = null, val publicPlaylistCount: Int, val playlists: List<Playlist> = emptyList())
    data class TopArtist(val id: String, val name: String, val coverTrackId: String? = null, val plays: Int)
    // SearchResult gana: val people: List<Person> = emptyList(), val playlists: List<Playlist> = emptyList()
    ```
  - `LibraryApi` gana: `savedPlaylists(): List<Playlist>`, `setPlaylistPublic(id: String, isPublic: Boolean): Playlist`, `savePlaylist(id: String)`, `unsavePlaylist(id: String)`, `myProfile(): MyProfile`, `userProfile(id: String): UserProfile`, `updateName(name: String): MyProfile`, `uploadAvatar(bytes: ByteArray, mimeType: String): MyProfile`, `removeAvatar(): MyProfile`, `topArtists(): List<TopArtist>` (`/me/top/artists?range=30d&limit=10`), `topTracks(): List<Track>` (`/me/top/tracks?range=30d&limit=10`). **`playlist(id)` pasa a `GET playlists/{id}`** (así `Downloads.fetch` y `BrowseTree` sirven también para las guardadas).
  - `OmniApi.avatarUrl(userId: String, version: Long): HttpUrl` → `<base>/api/v1/users/<id>/avatar?v=<version>`; `uploadAvatar` manda `PUT me/avatar` con el cuerpo binario y `Content-Type: <mimeType>`.
  - Room versión 3: `CollectionEntity` gana `val ownerName: String? = null` (dueño de una lista guardada); `MIGRATION_2_3` = `ALTER TABLE collections ADD COLUMN ownerName TEXT`; `DownloadedCollection` gana `ownerName: String?`; `DownloadControls.mark(key: String, title: String, coverTrackId: String?, ownerName: String? = null)`.
  - `SessionStore` guarda también `avatarVersion` (clave `avatarVersion`, `Long`); `SessionRepository.updateUser(user: User)` lo persiste y emite `SessionState.LoggedIn(user)` con los datos nuevos (sin tocar el token).

- [ ] **Step 1: Pruebas que fallan.** `OmniApiTest` (MockWebServer): `playlist("pl1")` pide `/api/v1/playlists/pl1` y lee `owner`, `isPublic`, `saved`; `setPlaylistPublic("pl1", true)` manda `PATCH /api/v1/me/playlists/pl1` con `{"isPublic":true}`; `savePlaylist`/`unsavePlaylist` → `PUT`/`DELETE /api/v1/me/saved-playlists/pl1`; `uploadAvatar(bytes, "image/png")` manda `PUT /api/v1/me/avatar` con esos bytes y ese tipo; `search` lee `people` y `playlists`, y una respuesta sin ellos da listas vacías; `avatarUrl("u1", 5)` termina en `/api/v1/users/u1/avatar?v=5`; `me()` lee `avatarVersion`. `MigrationTest`: `de2a3ConservaLasColeccionesYAnadeElDueno` (crear con el esquema `2.json`, insertar una colección, migrar → la fila sigue con `ownerName` null). `SessionRepositoryTest`: `updateUser` cambia el nombre y la versión del estado y de lo guardado, y el token sigue.
- [ ] **Step 2:** `source ~/Android/env.sh && cd android && ./gradlew testDebugUnitTest --tests '*OmniApiTest' --tests '*MigrationTest' --tests '*SessionRepositoryTest'` → FAIL.
- [ ] **Step 3:** Implementar; actualizar los fakes (`/me/playlists/pl1` → `/playlists/pl1`; métodos nuevos en `FakeLibraryApi` y `SampleLibrary`, apuntando la llamada en `calls`).
- [ ] **Step 4:** `./gradlew testDebugUnitTest lintDebug assembleRelease assembleDebugAndroidTest` → BUILD SUCCESSFUL y existe `app/schemas/…/3.json`.
- [ ] **Step 5: Commit** `Android: perfil y listas públicas en el cliente de la API (Room 3)`.

### Task 7: Android — perfil, círculo en Inicio y la cuenta

**Files:**
- Create: `android/app/src/main/java/dev/nimex/omniplayer/ui/components/Avatar.kt`, `ui/profile/{ProfileScreen.kt,ProfileViewModel.kt,UserProfileScreen.kt,UserProfileViewModel.kt,ProfileText.kt,EditProfileDialog.kt}`
- Modify: `ui/Nav.kt`, `ui/UiDeps.kt`, `ui/OmniAppUi.kt`, `ui/home/HomeScreen.kt`, `ui/downloads/{DownloadsScreen.kt,DownloadsViewModel.kt}`
- Test: `test/.../ui/profile/ProfileViewModelTest.kt`, `test/.../ui/profile/ProfileTextTest.kt`, `test/.../ui/ScreensTest.kt`

**Interfaces:**
- Consumes: `LibraryApi` y `SessionRepository.updateUser` (Tarea 6).
- Produces:
  - `@Composable fun Avatar(name: String, imageUrl: String?, size: Dp, modifier: Modifier = Modifier)` — foto con Coil recortada en círculo, o la inicial sobre `OmniGradient` (lo que hoy pinta `AccountRow`).
  - `fun profileLine(publicCount: Int, playsThisMonth: Int? = null): String` — mismas frases que la web.
  - `UiDeps`: `account` pasa a `val account: StateFlow<Account?>`; `Account(id: String, name: String, email: String, server: String, avatarVersion: Long? = null)`; nuevos `avatarUrl: (userId: String, version: Long) -> String?` y `onProfileChanged: (MyProfile) -> Unit` (llama a `SessionRepository.updateUser`).
  - `Routes.PROFILE = "perfil"`, `Routes.USER = "persona/{id}"`, `fun user(id: String)`.
  - `ProfileState(profile: MyProfile?, topArtists: List<TopArtist>, topTracks: List<Track>, loading: Boolean, offline: Boolean, error: String?, saving: Boolean)`; `ProfileViewModel(api: LibraryApi, connectivity: Connectivity, messages: Messages, onChanged: (MyProfile) -> Unit)` con `load()`, `rename(name: String)`, `uploadAvatar(bytes: ByteArray, mimeType: String)` (más de 10 MB → mensaje «La foto no puede pasar de 10 MB.» sin llamar al servidor), `removeAvatar()`.
  - `ProfileScreen(onBack, onOpenArtist, onOpenPlaylist)`: cabecera (`Avatar` 112 dp, «Perfil», nombre, `profileLine`), «Editar perfil»; «Tus artistas más escuchados este mes» y «Tus canciones más escuchadas este mes» con «Solo lo ves tú»; «Listas públicas»; «Cuenta» (la fila de `AccountRow` movida aquí, y «Cerrar sesión» con `LogoutConfirmDialog`). **Sin red:** nombre y correo de `deps.account`, `OfflineBanner`, sin secciones del servidor, y «Cuenta» con «Cerrar sesión» igual.
  - `EditProfileDialog`: campo «Nombre», «Cambiar foto» con `rememberLauncherForActivityResult(PickVisualMedia())` (`ImageOnly`; bytes con `contentResolver.openInputStream`, tipo con `getType` o `image/jpeg`), «Quitar foto», «Guardar».
  - `UserProfileScreen(id, onBack, onOpenPlaylist)` y `UserProfileViewModel(id, api, connectivity)`: `Avatar`, nombre, `profileLine(publicPlaylistCount)` y sus listas. Sin red: «Sin conexión.»
  - Inicio: a la derecha del saludo, antes del botón de descargas, `Avatar` de 36 dp con `contentDescription = "Tu perfil"` que navega a `Routes.PROFILE`.
  - Descargas y ajustes: desaparece la sección «Tu cuenta»; `DownloadsViewModel` deja de recibir `logoutAction`.

- [ ] **Step 1: Pruebas que fallan.** `ProfileTextTest` con los tres casos. `ProfileViewModelTest` (`FakeLibraryApi`, `MainDispatcherRule`): con red carga perfil, artistas y canciones (`calls` contiene `myProfile`, `topArtists`, `topTracks`); `rename("Lucía")` llama a `updateName` y a `onChanged` con el perfil nuevo; una foto de 11 MB no llama a `uploadAvatar` y enseña el mensaje; **sin red** (`failing = true`, conectividad apagada) no llama al servidor y el estado es `offline = true` sin `error` (Review Focus 4). `ScreensTest`: `perfil` pinta «Perfil», «Solo lo ves tú», «Cuenta» y «Cerrar sesión» y guarda la captura `android-perfil.png`; `perfilSinRed` (API falsa fallando, sin red) enseña «Cerrar sesión» y al pulsarlo y confirmar llama a `deps.logout`; Inicio tiene un nodo «Tu perfil» y Descargas ya no tiene «Tu cuenta».
- [ ] **Step 2:** `./gradlew testDebugUnitTest --tests '*Profile*' --tests '*ScreensTest'` → FAIL.
- [ ] **Step 3:** Implementar (en `OmniAppUi`, `account` sale de `graph.session.state` con `map`/`stateIn`).
- [ ] **Step 4:** `./gradlew testDebugUnitTest lintDebug assembleRelease assembleDebugAndroidTest` → BUILD SUCCESSFUL.
- [ ] **Step 5: Commit** `Android: perfil propio y ajeno, con el círculo en Inicio`.

### Task 8: Android — lista propia o ajena, guardadas, sin conexión y Android Auto

**Files:**
- Modify: `ui/collection/{CollectionViewModel.kt,CollectionScreen.kt}`, `ui/components/CollectionHeader.kt`, `ui/playlist/PlaylistScreen.kt`, `ui/Nav.kt`, `ui/library/{LibraryViewModel.kt,LibraryScreen.kt}`, `ui/home/HomeScreen.kt` (`downloadedLabel`), `ui/downloads/DownloadsScreen.kt` (subtítulo), `auto/BrowseTree.kt`
- Test: `test/.../ui/collection/PlaylistViewModelTest.kt`, `test/.../ui/library/LibraryViewModelTest.kt`, `test/.../downloads/DownloadsTest.kt`, `test/.../auto/BrowseTreeTest.kt`, `test/.../ui/ScreensTest.kt`

**Interfaces:**
- Consumes: `LibraryApi` y `DownloadControls.mark(…, ownerName)` (Tarea 6); `Routes.user` (Tarea 7).
- Produces:
  - `CollectionState` gana `owner: PlaylistOwner? = null`, `mine: Boolean = true`, `isPublic: Boolean = false`, `saved: Boolean = false`. `mine` = `owner == null || owner.id == <tu id>` (el id llega como parámetro nuevo `myId: String?` del `CollectionViewModel`, desde `deps.account`).
  - `CollectionViewModel.setPublic(value: Boolean)` (llama a `setPlaylistPublic`; mensajes «Ahora la lista es pública» / «Ahora la lista es privada»; si falla, el estado vuelve atrás y «No se ha podido cambiar. Comprueba la conexión.»).
  - `CollectionViewModel.toggleSaved()`: guardar → `savePlaylist`, «Guardada en tu biblioteca»; quitar → `unsavePlaylist` **y** `downloads.unmark(key)` si estaba descargada, «Quitada de tu biblioteca».
  - `toggleDownload()` en una lista ajena pasa `ownerName = owner.name` a `mark`.
  - Pantalla de lista: propia → interruptor «Pública» (`Switch` con etiqueta) en la cabecera; encenderlo pide `ConfirmDialog` «¿Hacer pública esta lista?» / «La verán todas las personas de este servidor.» / «Hacer pública». Ajena → subtítulo «de <nombre>» pulsable (`onOpenUser(owner.id)`), botón «Guardar en tu biblioteca» / «Quitar de tu biblioteca»; sin interruptor. Sin red: lo descargado, sin interruptor ni botón de guardar.
  - `PlaylistScreen(id, onBack, onOpenUser: (String) -> Unit)`; `CollectionScreen(kind, id, onBack, onOpenUser: (String) -> Unit = {})`.
  - `LibraryState` gana `saved: List<Playlist>`; `LibraryViewModel.load()` pide también `savedPlaylists()`; la pantalla las pinta tras las propias con «Lista · de <nombre>».
  - Descargado (Inicio, Descargas): una colección con `ownerName` se rotula «Lista · de <ownerName>».
  - Android Auto, carpeta `playlists` («Listas»): propias y luego guardadas (`api.savedPlaylists()`); subtítulo de las guardadas «de <nombre> · N canciones». Las hojas `playlist:<id>` no cambian (ya usan `api.playlist`).

- [ ] **Step 1: Pruebas que fallan.**
  - `PlaylistViewModelTest`: una lista con `owner.id == myId` → `mine = true`; `setPublic(true)` llama a `setPlaylistPublic("pl1", true)` y deja `isPublic = true`; si falla, vuelve a `false` y hay mensaje. Ajena → `mine = false`, `toggleSaved()` llama a `savePlaylist` y `saved = true`; quitarla estando marcada para descargar llama a `unmark("playlist:pl2")`; `toggleDownload()` en ajena llama a `mark` con `ownerName = "Ana"`.
  - `LibraryViewModelTest`: `saved` contiene lo de `savedPlaylists()`; si solo falla esa llamada, el resto se pinta y no hay error.
  - `DownloadsTest` (Review Focus 1): `playlist:pl2` marcada con `ownerName`; MockWebServer responde 404 en `/api/v1/playlists/pl2` → tras `refreshAll()` la colección ya no está; con 200 se conserva `ownerName`.
  - `BrowseTreeTest`: `listasIncluyenLasGuardadasConSuDueno` — con red, `playlists` devuelve «Para correr» y después «Ruta» con subtítulo que empieza por «de Ana»; las fakes de Auto sirven `/api/v1/me/saved-playlists`.
  - `ScreensTest`: `listaAjena` pinta «de Ana» y «Guardar en tu biblioteca» y no «Pública» (Review Focus 3); captura `android-lista-ajena.png`.
- [ ] **Step 2:** `./gradlew testDebugUnitTest --tests '*PlaylistViewModelTest' --tests '*LibraryViewModelTest' --tests '*DownloadsTest' --tests '*BrowseTreeTest' --tests '*ScreensTest'` → FAIL.
- [ ] **Step 3:** Implementar.
- [ ] **Step 4:** `./gradlew testDebugUnitTest lintDebug assembleRelease assembleDebugAndroidTest` → BUILD SUCCESSFUL.
- [ ] **Step 5: Commit** `Android: listas públicas, guardar las de otros, sin conexión y en el coche`.

### Task 9: Android — buscar personas y listas

**Files:**
- Modify: `ui/search/{SearchScreen.kt,SearchViewModel.kt}`, `ui/Nav.kt`, `androidTest/.../FakeOmniServer.kt` (`/search` con `people` y `playlists`; `/me/profile`, `/me/saved-playlists`)
- Test: `test/.../ui/search/SearchViewModelTest.kt`, `test/.../ui/ScreensTest.kt`

**Interfaces:**
- Consumes: `SearchResult.people`/`.playlists` (Tarea 6), `Avatar` (Tarea 7), `Routes.user`/`Routes.playlist`.
- Produces: `SearchScreen(onOpenAlbum, onOpenArtist, onOpenUser: (String) -> Unit, onOpenPlaylist: (String) -> Unit)`; secciones «Personas» (fila con `Avatar` 48 dp y «Perfil»; la tuya abre `Routes.PROFILE`) y «Listas» (portada, nombre, «de <nombre>») antes de artistas, solo con red y si hay resultados. Sin red, como ahora (solo canciones descargadas).

- [ ] **Step 1: Pruebas que fallan.** `SearchViewModelTest`: con red, el resultado conserva `people` y `playlists` de `api.search`; sin red, `people` y `playlists` vacíos y no se llama a `search`. `ScreensTest` `buscarPersonasYListas`: con `SampleLibrary.search` devolviendo a «Ana» y «Ruta», se ven «Personas», «Ana», «Listas» y «de Ana»; captura `android-buscar-personas.png`.
- [ ] **Step 2:** `./gradlew testDebugUnitTest --tests '*SearchViewModelTest' --tests '*ScreensTest'` → FAIL.
- [ ] **Step 3:** Implementar.
- [ ] **Step 4:** `./gradlew testDebugUnitTest lintDebug assembleRelease assembleDebugAndroidTest` → BUILD SUCCESSFUL. Si hay un emulador arrancado (`adb devices` enseña solo `emulator-…`), además `./gradlew connectedDebugAndroidTest` → verde; nunca con el móvil conectado.
- [ ] **Step 5: Commit** `Android: buscar personas y listas públicas`.

### Task 10: Cierre — todo verde y README

**Files:**
- Modify: `README.md` (una línea en lo que hace la app: perfil, listas públicas; y que la foto vive en `DATA_DIR/avatars`, que entra en la copia de `DATA_DIR`)

- [ ] **Step 1:** `pnpm typecheck && pnpm lint && pnpm test && pnpm test:e2e` → verde; `fuser -k 4310/tcp 4311/tcp 4312/tcp`.
- [ ] **Step 2:** `source ~/Android/env.sh && cd android && ./gradlew testDebugUnitTest lintDebug assembleRelease assembleDebugAndroidTest` → BUILD SUCCESSFUL.
- [ ] **Step 3:** `git grep -niE '1db954|1ed760|spotify' -- src android/app/src server` → sin resultados.
- [ ] **Step 4: Commit** `README: perfil y listas públicas`.
