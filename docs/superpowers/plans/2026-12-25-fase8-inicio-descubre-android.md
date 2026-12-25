# Fase 8, bloque 2 (Android): Inicio, Mix, Más escuchado y Descubre — plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** que la app de Android tenga el Inicio, Tu mix del día, Lo más escuchado, los artistas de fuera y el buscador «fuera de tu biblioteca» como la web.

**Architecture:** la API de Android gana las llamadas de Deezer y descargas; dos piezas de toda la app en `discover/` (`PreviewPlayer` para los fragmentos, `ExternalDownloads` para las descargas de administrador) se pasan por `UiDeps`; el mix es un `CollectionKind` más; Lo más escuchado y el artista de fuera son pantallas nuevas; Inicio y buscador amplían sus `ViewModel`.

**Tech Stack:** Kotlin 2.1, Jetpack Compose (BOM 2024.12.01), Media3 1.5.1 (ExoPlayer + datasource-okhttp), OkHttp, kotlinx.serialization, DataStore Preferences, Coil 3; tests con JUnit, Robolectric y MockWebServer.

**Spec:** `docs/superpowers/specs/2026-12-25-fase8-inicio-descubre-android-design.md`

## Global Constraints

- Antes de Gradle: `source ~/Android/env.sh` (el JDK del sistema rompe la compilación). Tests: `cd android && ./gradlew :app:testDebugUnitTest`.
- Sin Hilt: las dependencias nuevas van en `AppGraph` (perezosas) y llegan a las pantallas por `UiDeps`/`LocalDeps`.
- Ningún cambio en el servidor (`server/`) ni en la web (`src/`).
- Textos en español, copiados tal cual de la spec (y de la web donde la spec lo dice).
- Las imágenes de fuera y los fragmentos se piden a nuestro servidor con el Bearer (`bearerClient`), como las portadas.
- Los avisos al usuario van por `Messages.show`.
- Los fragmentos nunca pasan por `PlayerControls`/`PlaybackService`: ni cola, ni notificación, ni escuchas, ni «seguir por donde iba».
- Cada tarea termina con todos los tests de la app en verde y un commit cuyo mensaje acaba en `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.

## Review Focus

1. Descarga terminada cuando ya suena otra cosa: debe avisar «“Título” ya está en tu biblioteca» y no cortar. (Tarea 2.)
2. Pedir dos descargas seguidas: solo la última pedida puede sonar al acabar; tocar una ya en curso no lanza otra. (Tarea 2.)
3. Deezer caído: el Inicio y «Todo» en el buscador salen sin lo de fuera y sin error; «Fuera de tu biblioteca» lo dice. (Tareas 6 y 7.)
4. Fragmento sonando y el usuario da al play del reproductor principal: el fragmento se para. (Tarea 2.)
5. Sin conexión: Inicio solo con lo descargado, buscador sin pastillas, Lo más escuchado con el aviso de sin conexión; el mix descargado se abre desde «Descargado». (Tareas 3, 4, 6 y 7.)

---

### Task 1: API de Android

**Files:**
- Modify: `android/app/src/main/java/dev/nimex/omniplayer/api/Models.kt`, `api/LibraryApi.kt`, `api/OmniApi.kt`
- Modify: `ui/UiDeps.kt` (`Account.role`), `ui/OmniAppUi.kt` (rellenar `role`, URLs nuevas), `ui/home/HomeViewModel.kt` y `ui/profile/ProfileViewModel.kt` (nuevo tipo de `mix()` y parámetros de top)
- Test: `android/app/src/test/java/dev/nimex/omniplayer/api/OmniApiTest.kt`, `ui/Fakes.kt`

**Interfaces:**
- Produces (en `Models.kt`, todas `@Serializable`):
  - `data class Mix(val tracks: List<Track>, val generatedFor: String)`
  - `data class DiscoverArtist(val deezerId: Long, val name: String, val because: List<String> = emptyList())`
  - `data class ExternalArtist(val deezerId: Long, val name: String, val fans: Long = 0)`
  - `data class ExternalTrack(val deezerId: Long, val title: String, val artist: String, val album: String, val durationMs: Long? = null, val trackId: String? = null)`
  - `data class DownloadJob(val id: String, val deezerTrackId: Long, val title: String, val artist: String, val status: String, val progress: Double? = null, val error: String? = null, val trackId: String? = null)` con `val finished: Boolean get() = status == "done" || status == "failed"`
- Produces (en `LibraryApi`):
  - `suspend fun mix(): Mix` (antes `List<Track>`)
  - `suspend fun topTracks(range: String = "30d", limit: Int? = 10): List<Track>` y `suspend fun topArtists(range: String = "30d", limit: Int? = 10): List<TopArtist>` (con `limit = null` no se manda `limit`)
  - `suspend fun track(id: String): Track` (`GET tracks/:id`)
  - `suspend fun discover(): List<DiscoverArtist>` (`GET me/discover` → `{artists}`)
  - `suspend fun externalArtist(deezerId: Long): Pair<ExternalArtist, List<ExternalTrack>>` (`GET discover/artists/:id` → `{artist, tracks}`)
  - `suspend fun externalSearch(q: String): List<ExternalTrack>` (`GET discover/search?q=` → `{tracks}`)
  - `suspend fun startDownload(deezerTrackId: Long): DownloadJob` (`POST downloads {deezerTrackId}`)
  - `suspend fun downloadJob(id: String): DownloadJob` (`GET downloads/:id`)
- Produces (en `UiDeps`): `val externalPictureUrl: (Long) -> String?`, `val externalCoverUrl: (Long) -> String?` (rutas `discover/artists/:id/picture` y `discover/tracks/:id/cover` bajo `api/v1`, como `coverUrl`); `Account` gana `val role: String = "user"` y `val isAdmin: Boolean get() = role == "admin"`.

- [ ] **Step 1:** Tests en `OmniApiTest` con MockWebServer, uno por llamada nueva: ruta y método pedidos (`/api/v1/me/discover`, `/api/v1/discover/artists/42`, `/api/v1/discover/search?q=ab`, `POST /api/v1/downloads` con cuerpo `{"deezerTrackId":7}`, `/api/v1/downloads/j1`, `/api/v1/tracks/t1`, `/api/v1/me/top/tracks?range=all` sin `limit`) y que se lee la respuesta (p. ej. `mix().generatedFor == "2026-12-25"`).
- [ ] **Step 2:** Ejecutar `./gradlew :app:testDebugUnitTest --tests '*OmniApiTest*'`: falla por compilación.
- [ ] **Step 3:** Implementar modelos, llamadas y `Account.role`; adaptar `HomeViewModel` (`api.mix().tracks`) y `FakeLibraryApi` (nuevas propiedades `mixGeneratedFor = "2026-12-25"`, `discoverArtists`, `externalArtist`, `externalTracks`, `externalSearchResult`, `jobs: ArrayDeque<DownloadJob>` que devuelve `downloadJob` en orden, todas registrando `hit("...")` como las demás).
- [ ] **Step 4:** Todos los tests de la app en verde.
- [ ] **Step 5:** Commit «Android: API de Deezer, descargas y mix con fecha».

### Task 2: Fragmentos y descargas de fuera (`discover/`)

**Files:**
- Create: `android/app/src/main/java/dev/nimex/omniplayer/discover/PreviewPlayer.kt`, `discover/ExternalDownloads.kt`, `discover/ExternalPlay.kt`
- Modify: `AppGraph.kt`, `ui/UiDeps.kt`, `ui/OmniAppUi.kt`
- Test: `android/app/src/test/java/dev/nimex/omniplayer/discover/PreviewPlayerTest.kt`, `discover/ExternalDownloadsTest.kt`, `discover/ExternalPlayTest.kt`

**Interfaces:**
- Consumes: Task 1 (`track`, `startDownload`, `downloadJob`, `DownloadJob`, `ExternalTrack`, `Account.isAdmin`); `PlayerControls.nowPlaying`, `PlayerControls.togglePlay()`.
- Produces:
  - `interface ClipAudio { fun play(url: String); fun pause(); fun resume(); fun stop(); var onState: (playing: Boolean, failed: Boolean) -> Unit }` y su versión real `ExoClipAudio(context, client: OkHttpClient)` (un `ExoPlayer` propio con `OkHttpDataSource.Factory(bearerClient(...))`, sin `MediaSession`, `handleAudioFocus = true`, debe usarse desde el hilo principal).
  - `class PreviewPlayer(audio: ClipAudio, player: PlayerControls, previewUrl: (Long) -> String?, messages: Messages, scope: CoroutineScope)` con `val state: StateFlow<PreviewState>`, `data class PreviewState(val deezerId: Long? = null, val playing: Boolean = false)`, `fun toggle(deezerId: Long)`, `fun stop()`. Reglas: al poner uno se pausa el principal si suena; si `player.nowPlaying.isPlaying` pasa a `true`, `stop()`; si falla, `stop()` y aviso «No se ha podido poner el fragmento.».
  - `class ExternalDownloads(api: LibraryApi, player: PlayerControls, play: (List<Track>) -> Unit, messages: Messages, scope: CoroutineScope, onLibraryChanged: () -> Unit, pollMs: Long = 700)` con `val jobs: StateFlow<Map<Long, DownloadJob>>` y `fun start(t: ExternalTrack)`. Reglas (spec «Descargas de fuera»): guarda `latest` y la canción que sonaba al pedir; ignora si ya hay un trabajo sin terminar para ese id; al acabar quita el trabajo de `jobs`, llama `onLibraryChanged()`, y suena (`api.track` + `play`) solo si `latest == id` y la canción actual no ha cambiado; si no, «“Título” ya está en tu biblioteca»; fallo: «No se ha podido descargar “Título”. <error>» (sin el error si es null); excepción de red: su mensaje.
  - `fun describe(job: DownloadJob): String` → «En cola…», «Buscando en YouTube…», «Descargando… N %» (`progress` redondeado, 0 si null), «Guardando en tu biblioteca…», o `""`.
  - `class ExternalPlay(preview: PreviewPlayer, downloads: ExternalDownloads, api: LibraryApi, play: (List<Track>) -> Unit, isAdmin: () -> Boolean, messages: Messages, scope: CoroutineScope)` con `fun play(t: ExternalTrack)`: con `trackId`, `preview.stop()` y suena la tuya (`api.track`); si admin, `preview.stop()` y `downloads.start(t)`; si no, `preview.toggle(t.deezerId)`.
  - `UiDeps` gana `val preview: PreviewPlayer`, `val externalDownloads: ExternalDownloads`, `val externalPlay: ExternalPlay`. En `OmniAppUi`, `play` = `deps.play(tracks, 0, false, true)` (vuelve al hilo principal como `startRadio`), `onLibraryChanged` emite en un `MutableSharedFlow<Unit>` de `AppGraph` llamado `libraryChanged` que usarán Inicio y buscador.

- [ ] **Step 1:** Tests con `FakeClipAudio`, `FakePlayerControls` y `FakeLibraryApi` (corrutinas de test con tiempo virtual), uno por regla:
  - `PreviewPlayerTest`: poner uno pausa el principal; tocar el mismo lo pausa; si el principal empieza a sonar se para (`state.deezerId == null`); un fallo avisa «No se ha podido poner el fragmento.».
  - `ExternalDownloadsTest`: descarga que acaba suena con `track(trackId)`; si la canción actual cambia mientras se baja, no suena y avisa «“T” ya está en tu biblioteca»; dos pedidas, solo suena la última; tocar una en curso no llama a `startDownload` otra vez; `failed` avisa «No se ha podido descargar “T”. Sin resultados»; `onLibraryChanged` se llama una vez al acabar bien; `describe` con los cuatro estados.
  - `ExternalPlayTest`: las tres ramas (tuya, admin, fragmento).
- [ ] **Step 2:** Ejecutarlos: fallan por compilación.
- [ ] **Step 3:** Implementar las tres clases y cablearlas en `AppGraph` (perezosas) y `UiDeps`.
- [ ] **Step 4:** Todos los tests en verde.
- [ ] **Step 5:** Commit «Android: fragmentos de 30 s y descargas de fuera».

### Task 3: Tu mix del día

**Files:**
- Modify: `ui/collection/CollectionViewModel.kt` (`CollectionKind.MIX`), `ui/collection/CollectionScreen.kt`, `ui/collection/HeaderMenu.kt`, `downloads/Downloads.kt` (clave `MIX = "mix"`), `ui/components/Format.kt` (`downloadedLabel("mix") == "Lista"`), `ui/Nav.kt` (ruta `mix`)
- Test: `android/app/src/test/java/dev/nimex/omniplayer/ui/collection/MixViewModelTest.kt`, `downloads/DownloadsTest.kt` (o el que ya cubra la clave de «Me gusta»)

**Interfaces:**
- Consumes: Task 1 (`mix(): Mix`); `Playlists.create(name)` y `Playlists.addTracks(id, name, tracks)` del bloque 1.
- Produces: `Routes.MIX = "mix"`; `CollectionViewModel` con `kind == MIX`: clave de descarga `Downloads.MIX`, etiqueta «Lista», título «Tu mix del día», subtítulo «Lo que más escuchas y cosas parecidas de tu biblioteca. Cambia cada día.» seguido del número de canciones y la duración como las listas; `fun saveMixAsList(onCreated: (String) -> Unit)`; `fun mixListName(generatedFor: String): String` (función de nivel superior) → «Mix del 25 de diciembre» (día sin cero delante y mes en minúsculas en español, a partir de AAAA-MM-DD, sin zona horaria). Sin canciones, el cuerpo dice «Todavía no hay música para hacer un mix.». El menú de cabecera del mix tiene una opción «Guardar como lista». `Downloads` resuelve la clave `mix` con `api.mix().tracks`.

- [ ] **Step 1:** Tests: `mixListName("2026-12-25") == "Mix del 25 de diciembre"` y `mixListName("2026-03-01") == "Mix del 1 de marzo"`; el `ViewModel` de mix carga título y canciones de `FakeLibraryApi.mixTracks`; `saveMixAsList` crea la lista «Mix del 25 de diciembre», le añade todas las canciones en orden y llama a `onCreated` con su id; mix vacío deja `tracks` vacío; la clave de descarga es `"mix"` y `Downloads` sabe bajarla.
- [ ] **Step 2:** Ejecutarlos: fallan.
- [ ] **Step 3:** Implementar y añadir la ruta en `Nav.kt` (`CollectionScreen(CollectionKind.MIX, null, …)`, al guardar navega a `Routes.playlist(id)`).
- [ ] **Step 4:** Todos los tests en verde.
- [ ] **Step 5:** Commit «Android: página de Tu mix del día».

### Task 4: Lo más escuchado

**Files:**
- Create: `ui/top/TopViewModel.kt`, `ui/top/TopScreen.kt`
- Modify: `ui/Nav.kt` (ruta `mas-escuchado`)
- Test: `android/app/src/test/java/dev/nimex/omniplayer/ui/top/TopViewModelTest.kt`, `ui/ScreensTest.kt`

**Interfaces:**
- Consumes: Task 1 (`topTracks(range, null)`, `topArtists(range, null)`).
- Produces: `Routes.TOP = "mas-escuchado"`; `TopViewModel(api, connectivity)` con `state: StateFlow<TopState>` (`range: String = "30d"`, `loading`, `error`, `offline`, `artists: List<TopArtist>`, `tracks: List<Track>`) y `fun setRange(range: String)`, que vuelve a pedir; la pantalla vuelve a pedir al abrirse. Pastillas «Últimos 30 días» / «Siempre»; fila «Tus artistas más escuchados» con «1 escucha» / «N escuchas»; «Canciones» con `TrackRow` normal (menú incluido) y `deps.play(tracks, i, false, true)`; vacío con los textos de la spec; sin conexión, `OfflineBanner`.

- [ ] **Step 1:** Tests: carga con `range=30d` y sin `limit`; `setRange("all")` pide `range=all`; el texto vacío correcto para cada rango; `ScreensTest`: «1 escucha» y «3 escuchas» salen bajo los artistas.
- [ ] **Step 2:** Ejecutarlos: fallan.
- [ ] **Step 3:** Implementar.
- [ ] **Step 4:** Todos los tests en verde.
- [ ] **Step 5:** Commit «Android: Lo más escuchado».

### Task 5: Artista de fuera y fila de canción de fuera

**Files:**
- Create: `ui/discover/ExternalArtistViewModel.kt`, `ui/discover/ExternalArtistScreen.kt`, `ui/components/ExternalTrackRow.kt`
- Modify: `ui/Nav.kt` (ruta `fuera/{id}`)
- Test: `android/app/src/test/java/dev/nimex/omniplayer/ui/discover/ExternalArtistViewModelTest.kt`, `ui/ScreensTest.kt`

**Interfaces:**
- Consumes: Task 1 (`externalArtist`, `externalPictureUrl`, `externalCoverUrl`, `Account.isAdmin`); Task 2 (`externalPlay`, `preview.state`, `externalDownloads.jobs`, `describe`).
- Produces: `Routes.external(deezerId: Long) = "fuera/$deezerId"`; `@Composable fun ExternalTrackRow(t: ExternalTrack, line: String)` que lee de `LocalDeps` el estado de fragmento y descarga: ▶/⏸ o «ocupado» (deshabilitado), portada de fuera, título, `line` o `describe(job)` mientras se baja, «En tu biblioteca» si `trackId != null`, duración. Etiqueta accesible: «Descargando T», «Escuchar fragmento de T» / «Pausar fragmento de T», o «Reproducir T». La pantalla del artista con los textos de la spec (fans con `NumberFormat` de `es-ES`) y `preview.stop()` al salir (`DisposableEffect`).

- [ ] **Step 1:** Tests: el `ViewModel` carga artista y canciones; error de red → error con reintento; `ScreensTest`: «12.345 fans en Deezer», la línea de administrador frente a la de usuario, «En tu biblioteca» solo en la que tiene `trackId`, «Deezer no tiene canciones de este artista.» sin canciones, y que tocar el ▶ llama a `externalPlay.play`.
- [ ] **Step 2:** Ejecutarlos: fallan.
- [ ] **Step 3:** Implementar.
- [ ] **Step 4:** Todos los tests en verde.
- [ ] **Step 5:** Commit «Android: artistas de fuera de tu biblioteca».

### Task 6: Inicio

**Files:**
- Modify: `ui/home/HomeViewModel.kt`, `ui/home/HomeScreen.kt`, `ui/components/Cards.kt` (pastilla de acceso rápido y portada en mosaico), `ui/Nav.kt` (abrir mix, más escuchado y artista de fuera)
- Test: `android/app/src/test/java/dev/nimex/omniplayer/ui/home/HomeViewModelTest.kt`, `ui/ScreensTest.kt`

**Interfaces:**
- Consumes: Task 1 (`mix(): Mix`, `topTracks()`, `discover()`, `albums(0, 12, "recent")`, `albums(0, 500, "title")` como la biblioteca, `artists()`); Task 2 (`AppGraph.libraryChanged`); rutas de las tareas 3–5.
- Produces: `HomeState` gana `quick: List<Album>`, `top: List<Track>`, `discover: List<DiscoverArtist>`, `added: List<Album>`, `artists: List<Artist>`, `albums: List<Album>` y pierde `recent`; `HomeViewModel(…, today: () -> Long = { System.currentTimeMillis() / 86_400_000 })`; `fun <T> rotate(list: List<T>, n: Int, day: Long): List<T>` (nivel superior) = `List(min(n, size)) { list[((day * 7 + it) % size).toInt()] }`, vacía si `list` lo está; `fun quickAccess(recent: List<Album>, added: List<Album>): List<Album>` = sin repetir por `id`, como mucho 8. `@Composable fun MosaicCover(trackIds: List<String>, modifier)`: 2×2 con las 4 primeras si hay 4, si no la primera.
- Orden de la pantalla y textos: los de la spec («Hecho para ti», «Tu mix del día», «Tus más escuchadas», «Lo que más has escuchado este mes», «Descubre fuera de tu biblioteca», «Añadidos hace poco», «Tus artistas», «Álbumes», «Descargado»). Subtítulo del mix: los 3 primeros artistas distintos de sus canciones (quitando «feat.»/«ft.»/«featuring» y lo que sigue), unidos con «, ». Cada sección se pide por su cuenta; si `discover()` falla, la fila no sale y no cuenta para el error general. Recarga al emitir `libraryChanged`.

- [ ] **Step 1:** Tests: `quickAccess` junta, quita repetidos y corta en 8; `rotate` con `day = 3`, lista de 10 y `n = 12` da 10 elementos empezando por el índice 1; sin `discover` (excepción) el resto carga y `error == null`; la tarjeta del mix y la de más escuchadas no salen sin canciones; `ScreensTest`: orden de los títulos de sección con todo lleno; sin conexión solo «Descargado».
- [ ] **Step 2:** Ejecutarlos: fallan.
- [ ] **Step 3:** Implementar.
- [ ] **Step 4:** Todos los tests en verde.
- [ ] **Step 5:** Commit «Android: Inicio como en la web».

### Task 7: Buscador dentro y fuera de la biblioteca

**Files:**
- Create: `ui/search/SearchSettings.kt`
- Modify: `ui/search/SearchViewModel.kt`, `ui/search/SearchScreen.kt`, `AppGraph.kt` (DataStore `search_settings`), `ui/UiDeps.kt`
- Test: `android/app/src/test/java/dev/nimex/omniplayer/ui/search/SearchViewModelTest.kt`, `ui/ScreensTest.kt`

**Interfaces:**
- Consumes: Task 1 (`externalSearch`); Task 2 (`AppGraph.libraryChanged`, `preview.stop()`); Task 5 (`ExternalTrackRow`).
- Produces: `enum class SearchScope { ALL, LIBRARY, OUTSIDE }`; `class SearchSettings(dataStore)` con `val scope: Flow<SearchScope>` (por defecto `ALL`) y `suspend fun setScope(s)`, como `DownloadSettings`; `SearchState` gana `scope`, `external: List<ExternalTrack>`, `externalSearching`, `externalFailed`, `shown: Int = 25`; `fun setScope(s)`, `fun showMore()` (+25). Reglas: en `OUTSIDE` no se pide `api.search`; en `LIBRARY` no se pide `externalSearch`; `externalSearch` solo con 2 letras o más; en `ALL` se enseñan como mucho 10 de fuera al final y nada si falla o está vacío; en `OUTSIDE` de 25 en 25 con «Mostrar más» y los textos de la spec; sin conexión, ni pastillas ni búsqueda de fuera. Título de la parte de fuera «Fuera de tu biblioteca» y debajo «Dale al play y se descarga a tu biblioteca.» (admin) o «Escucha 30 segundos de cada una.». `preview.stop()` al salir de la pantalla.

- [ ] **Step 1:** Tests: el ámbito se guarda y se lee; `OUTSIDE` no llama a `search`; `LIBRARY` no llama a `externalSearch`; con una letra no se busca fuera; `ALL` con 30 de fuera enseña 10; fallo de fuera en `ALL` sin error visible y en `OUTSIDE` con «Ahora no se puede buscar fuera de tu biblioteca. Prueba en un rato.»; `showMore` pasa de 25 a 50; `ScreensTest`: pastillas presentes con red y ausentes sin ella.
- [ ] **Step 2:** Ejecutarlos: fallan.
- [ ] **Step 3:** Implementar.
- [ ] **Step 4:** Todos los tests en verde.
- [ ] **Step 5:** Commit «Android: buscar fuera de tu biblioteca».

### Task 8: Prueba en el móvil

- [ ] **Step 1:** `./gradlew :app:testDebugUnitTest :app:assembleRelease` en verde; `adb install -r android/app/build/outputs/apk/release/app-release.apk`.
- [ ] **Step 2:** Nimex comprueba en el móvil:
  - el orden del Inicio;
  - mix (abrir, aleatorio, guardar como lista, descargar);
  - más escuchado con las dos pastillas;
  - un artista de fuera con el fragmento, que se para al tocar play en el reproductor;
  - una descarga de administrador que suena, otra cambiando de canción a mitad que solo avisa;
  - el buscador con las tres pastillas y «Mostrar más»;
  - el modo avión.
- [ ] **Step 3:** Si algo falla, se arregla con su test antes de cerrar.
