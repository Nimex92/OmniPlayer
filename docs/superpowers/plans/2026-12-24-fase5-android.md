# Fase 5: app de Android — plan de construcción

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** App nativa de Android para OmniPlayer que suena desde el servidor, guarda en el móvil lo marcado como «Descargar», funciona sin red y se maneja desde Android Auto.

**Architecture:** Un solo `MediaLibraryService` de Media3 (ExoPlayer) es el reproductor de todo: pantallas Compose, notificación, Bluetooth y Android Auto. Un cliente HTTP (OkHttp + kotlinx.serialization) habla con la API existente con `Authorization: Bearer`. Room guarda lo descargado, las escuchas pendientes y la última cola; WorkManager descarga y mantiene al día las colecciones marcadas. En el servidor solo cambia `POST /plays` (`clientPlayId`, compatible con la web).

**Tech Stack:** Kotlin 2.1.0, Android Gradle Plugin 8.7.3 (los dos ya están en la caché de Gradle del PC), Gradle 8.11.1 (wrapper), compileSdk/targetSdk 35, minSdk 29, Jetpack Compose (BOM estable más reciente compatible con Kotlin 2.1), Material 3, Media3 (exoplayer, session, datasource-okhttp), Room (KSP), WorkManager, DataStore, OkHttp, kotlinx.serialization, Coil. Pruebas: JUnit 4, MockWebServer, Robolectric, kotlinx-coroutines-test, Compose UI test en el emulador. Servidor: el de siempre (Hono + node:sqlite, vitest).

**Spec:** `docs/superpowers/specs/2026-12-24-fase5-android-design.md`

## Global Constraints

- Toda la app en `android/` dentro del repo; rama `fase-1-web`; commits solo de archivos propios; nada de cambiar de rama, stash ni reset.
- Herramientas: `source ~/Android/env.sh` antes de Gradle (JDK 21, `ANDROID_HOME=~/Android/Sdk`). No instalar nada en el sistema; Gradle puede bajar dependencias de Maven.
- Paquete `dev.nimex.omniplayer`; `minSdk 29`, `targetSdk 35`.
- Servidor por defecto `https://musica.example.com`; prefijo de la API `/api/v1`. Solo `https` con certificado válido (sin `networkSecurityConfig` que confíe en certificados de usuario ni en texto plano).
- **Nunca se guarda la contraseña.** Solo el token, cifrado con una clave del Android Keystore.
- Descargas: `quality=original`; escuchar desde el servidor: `quality=auto`. Lo descargado suena siempre desde el móvil.
- Descargas solo con wifi (`NetworkType.UNMETERED`) salvo que el ajuste «Descargar con datos» esté activo.
- Escuchas: `client` = `android` o `android-auto`; cada una con un `clientPlayId` (UUID).
- Paleta: tinta `#0b0811`, ciruela `#15101d`, ciruela-2 `#211a2d`, ciruela-3 `#2c2339`, línea `#2f2640`, texto `#f3eefb`, secundario `#a99cbd`, lila `#c4a5ff`, violeta `#8b5cf6` → orquídea `#d946ef`. Nada verde ni marca de Spotify; logo `public/logo.png`.
- Toda la interfaz en español.
- Las pruebas no salen a internet ni tocan el servidor de casa (MockWebServer / servidor de pruebas local).
- Al servidor de casa solo se despliega con permiso explícito de Nimex; instalar en su móvil, también con su permiso.
- Comprobaciones del servidor: `pnpm typecheck`, `pnpm lint`, `pnpm test`, `pnpm test:e2e` (después `fuser -k 4310/tcp 4311/tcp 4312/tcp`). De la app: `cd android && ./gradlew testDebugUnitTest lintDebug assembleDebug`.

## Review Focus

1. **Corte de red a mitad de una descarga o de un envío de escucha** → la descarga se reanuda sin archivos corruptos (se escribe en `.part` y se renombra); la escucha se reenvía sin duplicarse. Pruebas en las Tareas 1, 6 y 7.
2. **Token caducado (401) con descargas** → vuelve a pedir sesión y no borra nada; cerrar sesión sí lo borra todo. Prueba en la Tarea 4.
3. **Una canción en dos colecciones descargadas** → quitar una no borra el archivo que la otra necesita. Prueba en la Tarea 7.
4. **Sin red en el coche** → el árbol de Android Auto enseña solo lo descargado y la búsqueda por voz busca en lo descargado. Prueba en la Tarea 9.
5. **Escuchado sin red y luego en la web** → al volver la red, el móvil no pisa la cola de la web (`updatedAt` distinto). Prueba en la Tarea 6.

---

### Task 1: Servidor — `clientPlayId` en `POST /plays`

**Files:**
- Modify: `server/db.ts` (migración 6), `server/plays/routes.ts`, `api/openapi.yaml` (`/plays`), `tests/server/db.test.ts` (versión 6)
- Test: `tests/server/plays.test.ts`

**Interfaces:**
- Produces: `POST /api/v1/plays` con cuerpo `{ trackId, startedAt, client?, clientPlayId?: string (1–64, [\w-]), msPlayed?: int, completed?: boolean }` → `200 { id }`. Mismo `clientPlayId` y mismo usuario → misma `id`, sin fila nueva; `ms_played` = máximo de los dos; `completed` = 1 si alguno lo era.

- [ ] **Step 1: Pruebas que fallan** en `tests/server/plays.test.ts`, describe `'clientPlayId (app de Android)'`:
  - `'el mismo id dos veces es una sola escucha'`: dos POST con `clientPlayId: 'a1'`, `msPlayed` 30_000 y luego 61_000, `completed` true en el segundo → mismas `id`; `SELECT count(*)` = 1; `ms_played` 61_000, `completed` 1, `client` `'android'`.
  - `'otro usuario con el mismo id no choca'`: dos usuarios, mismo `clientPlayId` → dos filas.
  - `'sin clientPlayId, como siempre'`: dos POST iguales sin id → dos filas.
  - `'un clientPlayId raro se rechaza'`: `'../x'` → 400.
  - En `db.test.ts`, la versión esperada pasa a 6.
- [ ] **Step 2:** `pnpm test tests/server/plays.test.ts tests/server/db.test.ts` → FAIL.
- [ ] **Step 3:** Migración 6: `ALTER TABLE plays ADD COLUMN client_play_id TEXT; CREATE UNIQUE INDEX plays_client ON plays(user_id, client_play_id) WHERE client_play_id IS NOT NULL;`. En la ruta: con `clientPlayId`, `INSERT … ON CONFLICT(user_id, client_play_id) WHERE client_play_id IS NOT NULL DO UPDATE SET ms_played = max(ms_played, excluded.ms_played), completed = max(completed, excluded.completed)` y devolver la `id` de la fila (SELECT por `user_id, client_play_id`). Sin él, igual que ahora. Documentar los campos en `api/openapi.yaml`.
- [ ] **Step 4:** `pnpm test`, `pnpm typecheck`, `pnpm lint` → todo verde.
- [ ] **Step 5: Commit** `Escuchas: clientPlayId para reenviar sin duplicar (app de Android)`.

### Task 2: Proyecto Android que compila, con tema e icono

**Files:**
- Create: `android/settings.gradle.kts`, `android/build.gradle.kts`, `android/gradle.properties`, `android/gradle/libs.versions.toml`, `android/gradlew`, `android/gradlew.bat`, `android/gradle/wrapper/*`, `android/app/build.gradle.kts`, `android/app/src/main/AndroidManifest.xml`, `android/app/src/main/java/dev/nimex/omniplayer/MainActivity.kt`, `android/app/src/main/java/dev/nimex/omniplayer/ui/theme/{Color,Theme,Type}.kt`, `android/app/src/main/res/mipmap-*/ic_launcher*` (desde `public/logo.png` / `icon-maskable-512.png`), `android/app/src/main/res/values/strings.xml`, `android/.gitignore`
- Test: `android/app/src/test/java/dev/nimex/omniplayer/ui/theme/ColorTest.kt`

**Interfaces:**
- Produces: `object OmniColors { val Ink, Plum, Plum2, Plum3, Line, Fog, Haze, Lilac, Violet, Orchid: Color }`, `@Composable fun OmniTheme(content: @Composable () -> Unit)` (esquema oscuro de Material 3 con esos colores; `primary = Violet`, `secondary = Orchid`, `background = Ink`, `surface = Plum`, `onBackground = Fog`), `val OmniGradient: Brush` (violeta → orquídea, 135°).

- [ ] **Step 1:** `ColorTest`: los valores ARGB de `OmniColors` son exactamente los de Global Constraints.
- [ ] **Step 2:** Generar el wrapper con `~/Android/gradle-8.11.1/bin/gradle wrapper --gradle-version 8.11.1` dentro de `android/`; `./gradlew testDebugUnitTest` → FAIL (falta `OmniColors`).
- [ ] **Step 3:** Escribir el proyecto (una sola app, módulo `:app`), el tema, un `MainActivity` con `OmniTheme` y un texto «OmniPlayer», el icono adaptativo y `.gitignore` (`build/`, `.gradle/`, `local.properties`, `*.jks`, `keystore.properties`).
- [ ] **Step 4:** `./gradlew testDebugUnitTest lintDebug assembleDebug` → BUILD SUCCESSFUL; el APK existe en `app/build/outputs/apk/debug/`.
- [ ] **Step 5: Commit** `Android: proyecto base con el tema y el logo de OmniPlayer`.

### Task 3: Cliente de la API

**Files:**
- Create: `android/app/src/main/java/dev/nimex/omniplayer/api/{Models.kt,OmniApi.kt,ApiException.kt}`
- Test: `android/app/src/test/java/dev/nimex/omniplayer/api/OmniApiTest.kt`

**Interfaces:**
- Produces:
  - Modelos `@Serializable` con los nombres del contrato: `User(id, email, name, role)`, `Session(token, user)`, `Track(id, title, artist, album, albumId, artistId, trackNo: Int?, discNo: Int?, durationMs: Long?, codec: String?, bitrate: Int?, hasCover: Boolean)`, `Album(id, title, artist, artistId, year: Int?, trackCount, durationMs: Long, coverTrackId: String?)`, `Artist(id, name, albumCount, trackCount, coverTrackId: String?)`, `Playlist(id, name, trackCount, durationMs: Long, coverTrackIds, createdAt, updatedAt)`, `PlaylistEntry(id: Long, track: Track, addedAt: Long)`, `PlaylistDetail(... + entries)`, `PlaybackState(trackIds: List<String>? , tracks: List<Track>?, order: List<Int>, index: Int, positionMs: Long, shuffle: Boolean, repeat: String, device: String?, updatedAt: Long?)`, `SearchResult(artists, albums, tracks)`, `Recommendations(becauseYouListen: List<BecauseYouListen(artist: Artist, artists: List<Artist>)>, rediscover: List<Album>)`. JSON con `ignoreUnknownKeys = true` (el servidor manda campos como `videoSync` que la app no usa).
  - `class OmniApi(baseUrl: HttpUrl, client: OkHttpClient, token: () -> String?)` con funciones `suspend`: `login(email, password): Session`, `logout()`, `me(): User`, `mix(): List<Track>`, `recentAlbums(): List<Album>`, `recommendations(): Recommendations`, `likedTracks(): List<Track>`, `likedIds(): Set<String>`, `like(trackId)`, `unlike(trackId)`, `playlists(): List<Playlist>`, `playlist(id): PlaylistDetail`, `albums(offset, limit, sort): List<Album>`, `album(id): Pair<Album, List<Track>>`, `artists(): List<Artist>`, `artist(id): Pair<Artist, List<Album>>`, `artistTop(id): List<Track>`, `search(q): SearchResult`, `playback(): PlaybackState?`, `savePlayback(state: PlaybackState)`, `startPlay(trackId, startedAt, client, clientPlayId, msPlayed: Long? = null, completed: Boolean? = null): Long`, `updatePlay(id, msPlayed, completed)`, `streamUrl(trackId, quality: String): HttpUrl`, `coverUrl(trackId): HttpUrl`.
  - `class ApiException(val status: Int, message: String)`; `class UnauthorizedException : ApiException(401, …)`; los errores de red siguen siendo `IOException`.
  - Todas las peticiones llevan `Authorization: Bearer <token>` si `token()` no es nulo, y `User-Agent: OmniPlayer-Android/<versionName>`.

- [ ] **Step 1:** `OmniApiTest` con MockWebServer: `login` manda `{email,password}` a `/api/v1/auth/login` y devuelve la sesión; una petición con token lleva la cabecera Bearer; un 401 lanza `UnauthorizedException`; un 500 con `{"error":"x"}` lanza `ApiException(500, "x")`; `likedTracks` ignora campos desconocidos; `playback()` con `{"playback":null}` devuelve `null`; `startPlay` con `clientPlayId` manda los seis campos; `streamUrl("ab", "original")` es `<base>/api/v1/tracks/ab/stream?quality=original`.
- [ ] **Step 2:** `./gradlew testDebugUnitTest --tests '*OmniApiTest'` → FAIL.
- [ ] **Step 3:** Implementar.
- [ ] **Step 4:** Mismo comando → PASS.
- [ ] **Step 5: Commit** `Android: cliente de la API`.

### Task 4: Sesión e inicio de sesión

**Files:**
- Create: `android/app/src/main/java/dev/nimex/omniplayer/session/{TokenCipher.kt,SessionStore.kt,SessionRepository.kt}`, `android/app/src/main/java/dev/nimex/omniplayer/ui/login/LoginScreen.kt`, `android/app/src/main/java/dev/nimex/omniplayer/AppGraph.kt` (creación manual de dependencias, sin Hilt)
- Test: `android/app/src/test/java/dev/nimex/omniplayer/session/SessionRepositoryTest.kt` (Robolectric)

**Interfaces:**
- Consumes: `OmniApi` (Tarea 3).
- Produces:
  - `interface TokenCipher { fun encrypt(plain: String): ByteArray; fun decrypt(data: ByteArray): String }` — en la app, AES/GCM con clave del Android Keystore (`omniplayer-token`); en pruebas, una falsa.
  - `class SessionStore(dataStore, cipher)`: guarda `serverUrl`, `userEmail`, `userName`, `role` y el token cifrado.
  - `sealed interface SessionState { object LoggedOut; data class Expired(val email: String); data class LoggedIn(val user: User) }`
  - `class SessionRepository(store, apiFactory: (HttpUrl) -> OmniApi, onLogout: suspend () -> Unit)`: `val state: StateFlow<SessionState>`, `suspend fun login(server: String, email: String, password: String): Result<User>`, `suspend fun logout()` (llama al servidor si puede, borra token y llama a `onLogout`, que borra descargas, cola y escuchas pendientes de la cuenta), `fun onUnauthorized()` (pasa a `Expired`, no borra nada), `fun token(): String?`.
  - `LoginScreen`: servidor (rellenado con `https://musica.example.com`), correo, contraseña, botón «Entrar»; errores en español («Correo o contraseña incorrectos.», «Demasiados intentos. Espera un poco.», «No se puede conectar con el servidor.», «El servidor tiene que empezar por https://.»).

- [ ] **Step 1:** Pruebas: login correcto guarda token y usuario y el estado es `LoggedIn`; **lo guardado no contiene la contraseña** (se recorren las preferencias y ninguna contiene el texto de la contraseña); 401 en login → `Result.failure` con el mensaje de credenciales; `onUnauthorized()` → `Expired` y `onLogout` **no** se llama; `logout()` → `LoggedOut` y `onLogout` se llama una vez; un servidor `http://…` se rechaza sin llamar a la red.
- [ ] **Step 2:** FAIL. **Step 3:** Implementar (y `AppGraph` con `OmniApi` cuyo `token` sale de `SessionRepository`, y un interceptor que llama a `onUnauthorized()` en cualquier 401). **Step 4:** PASS + `assembleDebug`.
- [ ] **Step 5: Commit** `Android: inicio de sesión con el token cifrado`.

### Task 5: Base de datos local

**Files:**
- Create: `android/app/src/main/java/dev/nimex/omniplayer/data/{OmniDatabase.kt,Entities.kt,Daos.kt}`
- Test: `android/app/src/test/java/dev/nimex/omniplayer/data/DaosTest.kt` (Robolectric, Room en memoria)

**Interfaces:**
- Produces (Room, versión 1):
  - `CollectionEntity(key: String PK /* "likes", "album:<id>", "playlist:<id>", "track:<id>" */, title: String, coverTrackId: String?, addedAt: Long)`
  - `CollectionTrackEntity(collectionKey, trackId, position: Int)` PK (collectionKey, trackId)
  - `TrackEntity(id PK, title, artist, album, albumId, artistId, trackNo, discNo, durationMs, json: String /* Track serializado */)`
  - `FileEntity(trackId PK, state: String /* "missing","downloading","done","failed" */, bytes: Long, path: String?, error: String?, updatedAt: Long)`
  - `PendingPlayEntity(clientPlayId PK, trackId, startedAt, client, msPlayed, completed, serverId: Long?)`
  - `PlaybackSnapshotEntity(id = 0 PK, json: String /* PlaybackState */, savedAt: Long, serverUpdatedAt: Long?)`
  - DAOs: `CollectionDao` (`upsert`, `replaceTracks(key, ids)`, `delete(key)`, `all(): Flow<List<CollectionEntity>>`, `isMarked(key): Flow<Boolean>`), `FileDao` (`neededTrackIds(): List<String>` = todos los `trackId` de alguna colección; `orphans(): List<FileEntity>` = archivos `done` que ninguna colección pide; `upsert`, `byTrack(id)`, `doneIds(): Flow<Set<String>>`, `totalBytes(): Flow<Long>`), `PendingPlayDao` (`upsert`, `unsent()`, `delete`), `PlaybackDao` (`save`, `load`), `TrackDao` (`upsertAll`, `downloadedTracks(): Flow<List<TrackEntity>>`, `search(q)` en lo descargado por título/artista/álbum, sin acentos).
  - `suspend fun OmniDatabase.wipe()` borra todas las tablas.

- [ ] **Step 1:** Pruebas: una canción en dos colecciones aparece una vez en `neededTrackIds`; al borrar una colección no es huérfana; al borrar las dos sí; `doneIds` solo cuenta `done`; `search("cancion")` encuentra «Canción»; `wipe()` lo deja todo vacío.
- [ ] **Step 2:** FAIL. **Step 3:** Implementar. **Step 4:** PASS.
- [ ] **Step 5: Commit** `Android: base de datos local de descargas, escuchas y cola`.

### Task 6: Reproductor (servicio Media3), escuchas y «seguir por donde iba»

**Files:**
- Create: `android/app/src/main/java/dev/nimex/omniplayer/playback/{PlaybackService.kt,MediaItems.kt,TrackSource.kt,PlayReporter.kt,PlaybackSync.kt,Connectivity.kt}`; registrar el servicio en el manifest (`foregroundServiceType="mediaPlayback"`, permisos `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK`, `POST_NOTIFICATIONS`, `INTERNET`, `ACCESS_NETWORK_STATE`)
- Test: `android/app/src/test/java/dev/nimex/omniplayer/playback/{TrackSourceTest,PlayReporterTest,PlaybackSyncTest}.kt`

**Interfaces:**
- Consumes: `OmniApi`, `SessionRepository.token()`, DAOs de la Tarea 5.
- Produces:
  - `class TrackSource(fileDao, api, filesDir)`: `suspend fun uriFor(trackId): Uri` → `file://` si hay `FileEntity` `done` y el archivo existe; si no, `api.streamUrl(id, "auto")`. El `DataSource.Factory` de ExoPlayer es OkHttp con el Bearer.
  - `fun Track.toMediaItem(uri: Uri, coverUri: Uri): MediaItem` con `mediaId = track.id` y metadatos (título, artista, álbum, portada).
  - `interface Connectivity { val online: StateFlow<Boolean> }`
  - `class PlayReporter(api, pendingDao, connectivity, clock: () -> Long, ids: () -> String)`: `fun started(trackId, client)`, `fun progressed(msPlayed)`, `fun finished(msPlayed, completed)`, `suspend fun flush()` (manda las pendientes con `startPlay(... clientPlayId, msPlayed, completed)` en una sola petición y las borra al recibir 200; un `IOException` las deja). Con red, abre con `startPlay` y cierra con `updatePlay`, como la web; si algo falla, queda en pendientes.
  - `class PlaybackSync(api, playbackDao, connectivity, clock)`: `suspend fun restoreOnOpen(isPlaying: Boolean): PlaybackState?` (si suena algo, `null`; si no, la del servidor si hay red, si no la local), `suspend fun resumeState(): PlaybackState?` (para el play desde el coche o los auriculares: la más reciente entre la local y la del servidor), `suspend fun save(state)` (local siempre; al servidor si hay red y, si hubo un tramo sin red, solo cuando el `updatedAt` del servidor sigue siendo el último leído; si no, se queda solo local), `fun lastServerUpdatedAt(): Long?`.
  - `PlaybackService : MediaLibraryService` con ExoPlayer (`handleAudioBecomingNoisy = true`, audio focus de música), sesión con `setPlaybackResumption`/`onPlaybackResumption` usando `PlaybackSync.resumeState()`, informa a `PlayReporter` en las transiciones, guarda con `PlaybackSync.save` al cambiar de canción, al pausar y cada 15 s sonando. El árbol de navegación lo añade la Tarea 9.

- [ ] **Step 1:** Pruebas:
  - `TrackSourceTest`: con archivo descargado → `file://…`; con `FileEntity` `done` pero sin archivo → URL del servidor con `quality=auto`.
  - `PlayReporterTest`: con red, `started`+`finished` → un `startPlay` y un `updatePlay`; sin red → nada a la red, una pendiente; `flush()` con red → un `startPlay` con `clientPlayId`, `msPlayed`, `completed` y la pendiente se borra; si la respuesta se corta (MockWebServer `SocketPolicy.DISCONNECT_AFTER_REQUEST`) la pendiente sigue y el reintento usa el mismo `clientPlayId`.
  - `PlaybackSyncTest`: `restoreOnOpen(true)` → `null` sin llamar al servidor; sin red → la local; tras un tramo sin red, si el servidor tiene otro `updatedAt` (alguien escuchó en la web) `save` **no** hace `PUT`; si es el mismo, sí; `resumeState` elige la más reciente.
- [ ] **Step 2:** FAIL. **Step 3:** Implementar. **Step 4:** PASS + `assembleDebug`.
- [ ] **Step 5: Commit** `Android: reproductor de fondo, escuchas sin red y seguir por donde iba`.

### Task 7: Descargas y colecciones al día

**Files:**
- Create: `android/app/src/main/java/dev/nimex/omniplayer/downloads/{Downloads.kt,DownloadWorker.kt,SyncWorker.kt,DownloadSettings.kt}`
- Test: `android/app/src/test/java/dev/nimex/omniplayer/downloads/{DownloadsTest,DownloadWorkerTest}.kt` (Robolectric + `work-testing`)

**Interfaces:**
- Consumes: `OmniApi`, DAOs, `SessionRepository`.
- Produces:
  - `class DownloadSettings(dataStore)`: `val useMobileData: Flow<Boolean>` (por defecto `false`), `suspend fun setUseMobileData(Boolean)`.
  - `class Downloads(db, api, workManager, settings, filesDir)`:
    - `suspend fun mark(key: String, title: String, coverTrackId: String?)` — guarda la colección, pide sus canciones (`likes` → `likedTracks`, `album:` → `album`, `playlist:` → `playlist`, `track:` → la canción), guarda `TrackEntity`s y `CollectionTrackEntity`s, y encola la descarga.
    - `suspend fun unmark(key)` — borra la colección y los archivos que se queden huérfanos.
    - `suspend fun refreshAll()` — vuelve a pedir cada colección, añade lo nuevo, quita lo que ya no está y borra huérfanos.
    - `suspend fun removeAll()`, `fun isMarked(key): Flow<Boolean>`, `val progress: Flow<DownloadSummary(done: Int, total: Int, bytes: Long, failed: Int)>`.
    - `fun enqueue()` — `DownloadWorker` único (`ExistingWorkPolicy.KEEP`), restricción `UNMETERED` o `CONNECTED` según el ajuste; `SyncWorker` periódico cada 6 h con `UNMETERED` que llama a `refreshAll()` y luego `enqueue()`.
  - `DownloadWorker`: para cada `trackId` de `neededTrackIds()` sin archivo `done`, descarga `streamUrl(id, "original")` a `<filesDir>/music/<id>.part` (reanuda con `Range` si el `.part` existe), al terminar renombra a `<id>.<ext>` (extensión del `Content-Type`), `FileEntity` `done` con `bytes`. Un fallo de una canción la marca `failed` y sigue con las demás; reintenta con `Result.retry()` si hubo errores de red.

- [ ] **Step 1:** Pruebas:
  - `DownloadsTest`: marcar un álbum de 3 canciones → 3 `TrackEntity` y la colección; una canción en «likes» y en un álbum → quitar el álbum no borra su archivo; quitar los dos sí; `refreshAll()` con una canción nueva en la lista → se añade; con una quitada → su archivo se borra.
  - `DownloadWorkerTest`: descarga 2 canciones del MockWebServer y quedan `done` con su tamaño; con un `.part` de 100 bytes manda `Range: bytes=100-` y el archivo final es correcto; una canción que da 404 queda `failed` y la otra `done`; la restricción de red del trabajo es `UNMETERED` con el ajuste por defecto y `CONNECTED` con datos.
- [ ] **Step 2:** FAIL. **Step 3:** Implementar. **Step 4:** PASS.
- [ ] **Step 5: Commit** `Android: descargas para escuchar sin conexión`.

### Task 8: Pantallas

**Files:**
- Create: `android/app/src/main/java/dev/nimex/omniplayer/ui/{OmniApp.kt,Nav.kt,components/*.kt,home/HomeScreen.kt,search/SearchScreen.kt,library/LibraryScreen.kt,album/AlbumScreen.kt,artist/ArtistScreen.kt,playlist/PlaylistScreen.kt,likes/LikesScreen.kt,player/{PlayerScreen.kt,MiniPlayer.kt},downloads/DownloadsScreen.kt}` y sus `ViewModel`s; `PlayerConnection.kt` (envuelve el `MediaController` del servicio)
- Test: `android/app/src/test/java/dev/nimex/omniplayer/ui/**/*ViewModelTest.kt` (coroutines-test) y `android/app/src/androidTest/java/dev/nimex/omniplayer/SmokeTest.kt` (Compose UI test, emulador)

**Interfaces:**
- Consumes: todo lo anterior.
- Produces (pantallas, en español):
  - **Inicio:** «Tu mix» (`mix`), «Escuchado hace poco» (`recentAlbums`), «Porque escuchas X» y «Redescubre» (`recommendations`), «Descargado» si hay algo. Sin red: solo «Descargado» y un aviso «Sin conexión: solo suena lo descargado».
  - **Buscar:** caja de búsqueda con artistas, álbumes y canciones de tu biblioteca; sin red busca en lo descargado.
  - **Biblioteca:** Tus me gusta, Listas, Artistas, Álbumes, Descargas.
  - **Álbum / Artista / Lista / Tus me gusta:** cabecera con portada, ▶ (reproduce desde la primera), aleatorio, botón «Descargar» / «Descargado» (con el progreso) en álbum, lista y Tus me gusta; cada canción con ♥ y un menú «Descargar esta canción».
  - **Minirreproductor** abajo y **reproductor en grande** (portada, título, artista, barra, ⏮ ⏯ ⏭, aleatorio, repetir, ♥).
  - **Descargas / ajustes:** lo descargado y su tamaño total, lo que falta, lo fallido (con «Reintentar»), el interruptor «Descargar también con datos», «Quitar todas las descargas» (con confirmación), y «Cerrar sesión» (avisa de que borra las descargas).
  - El ♥ sin red se guarda y se manda al volver (cola en `PendingLikeEntity(trackId PK, liked: Boolean)`, añadida a Room en esta tarea como migración 1→2).

- [ ] **Step 1:** Pruebas de `ViewModel`: Inicio sin red solo expone lo descargado; Buscar sin red usa `TrackDao.search`; el botón Descargar de un álbum llama a `Downloads.mark("album:<id>", …)` y luego muestra el progreso; ♥ sin red queda en `PendingLikeEntity` y se envía con `flush` al volver la red. `SmokeTest` (emulador, servidor falso con MockWebServer en el propio test): login → Inicio con «Tu mix» → abrir un álbum → ▶ → el minirreproductor muestra la canción.
- [ ] **Step 2:** FAIL. **Step 3:** Implementar, siguiendo el aspecto de la web (fondo tinta, tarjetas ciruela, degradado violeta → orquídea en el botón ▶ principal). **Step 4:** `./gradlew testDebugUnitTest` PASS; arrancar el emulador `fluxify-test` en segundo plano y `./gradlew connectedDebugAndroidTest` PASS; capturas de Inicio, Álbum, Reproductor y Descargas con `adb exec-out screencap` para enseñárselas a Nimex.
- [ ] **Step 5: Commit** `Android: pantallas de la app`.

### Task 9: Android Auto

**Files:**
- Create: `android/app/src/main/java/dev/nimex/omniplayer/auto/{BrowseTree.kt,AutoSearch.kt}`, `android/app/src/main/res/xml/automotive_app_desc.xml`; modificar `PlaybackService.kt` (callbacks de `MediaLibrarySession`) y el manifest (`com.google.android.gms.car.application`).
- Test: `android/app/src/test/java/dev/nimex/omniplayer/auto/{BrowseTreeTest,AutoSearchTest}.kt`

**Interfaces:**
- Consumes: `OmniApi`, DAOs, `Connectivity`, `TrackSource`.
- Produces:
  - `class BrowseTree(api, db, connectivity)`: `suspend fun root(): MediaItem` y `suspend fun children(parentId: String): List<MediaItem>` con ids `root`, `home` (Tu mix y álbumes recientes), `likes`, `playlists`, `playlist:<id>`, `downloaded`, `artists`, `artist:<id>`, `albums`, `album:<id>`. Las carpetas son navegables y las canciones reproducibles; cada una con portada (`coverUrl`). **Sin red:** la raíz solo tiene `downloaded` (y las colecciones descargadas dentro), sin llamar a la red.
  - `class AutoSearch(api, db, connectivity)`: `suspend fun search(query: String): List<MediaItem>` — con red, `/search` (canciones primero, luego álbumes y artistas); sin red, `TrackDao.search`.
  - En `PlaybackService`: `onGetLibraryRoot`, `onGetChildren`, `onSearch`/`onGetSearchResult`, `onAddMediaItems` (resuelve los `mediaId` a `MediaItem`s con `TrackSource`; al elegir una canción de un álbum o lista se pone la colección entera en cola desde esa canción). Las escuchas que empiezan con el coche conectado usan `client = "android-auto"`.

- [ ] **Step 1:** Pruebas: la raíz con red tiene las 6 entradas en este orden (Inicio, Tus me gusta, Listas, Descargado, Artistas, Álbumes); sin red solo «Descargado» y no hay peticiones al MockWebServer; `children("album:x")` devuelve canciones reproducibles en orden; `AutoSearch("linkin")` con red llama a `/search?q=linkin`; sin red busca en lo descargado.
- [ ] **Step 2:** FAIL. **Step 3:** Implementar. **Step 4:** PASS; prueba a mano con el Desktop Head Unit (`$ANDROID_HOME/extras/google/auto/desktop-head-unit`; si no está instalado, instalarlo con `sdkmanager "extras;google;auto"`) contra el emulador: navegar, reproducir, buscar por texto; capturas.
- [ ] **Step 5: Commit** `Android: Android Auto`.

### Task 10: APK firmado, instrucciones y comprobación final

**Files:**
- Modify: `android/app/build.gradle.kts` (firma de `release` leída de `android/keystore.properties`, que no se sube), `README.md` (sección «App de Android»)
- Create: clave en `~/Android/keystores/omniplayer.jks` (fuera del repo; contraseña generada al azar y guardada solo en `android/keystore.properties`, que está en `.gitignore`)

**Interfaces:**
- Consumes: todo.

- [ ] **Step 1:** Generar la clave con `keytool` y `keystore.properties`; comprobar con `git status` que no aparecen.
- [ ] **Step 2:** `./gradlew testDebugUnitTest lintDebug assembleRelease` → BUILD SUCCESSFUL; `apksigner verify` del APK de `release` → correcto.
- [ ] **Step 3:** README: cómo compilar, cómo instalar con `adb install -r` (por cable o por wifi con «Depuración inalámbrica»), y cómo activar en Android Auto «Ajustes → tocar 10 veces la versión → ⋮ → Ajustes de desarrollador → Fuentes desconocidas».
- [ ] **Step 4:** Servidor: `pnpm typecheck && pnpm lint && pnpm test && pnpm test:e2e` verde (la Tarea 1 es el único cambio en el servidor).
- [ ] **Step 5: Commit** `Android: APK firmado e instrucciones de instalación`; avanzar main con `git fetch -q . fase-1-web:main`.
- [ ] **Step 6:** Preguntar a Nimex por separado: desplegar la Tarea 1 en el servidor (copia de la base de datos antes) e instalar el APK en su móvil. Nada de eso sin su sí.
