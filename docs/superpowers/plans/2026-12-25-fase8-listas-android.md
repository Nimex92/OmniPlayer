# Fase 8, bloque 1: listas y menú de canción en Android — plan de implementación

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Que la app Android gestione listas (crear, renombrar, borrar, añadir, quitar, reordenar arrastrando) y que el «⋯» de canción tenga las opciones de la web.

**Architecture:** Una clase `Playlists` en `UiDeps` (como `Likes`) reúne las llamadas al servidor, los avisos y el refresco de descargas. Un `TrackMenu` común sustituye al menú de `TrackRow`. `CollectionViewModel` gana la edición de listas y `CollectionScreen` el arrastre con Reorderable.

**Tech Stack:** Kotlin 2.1, Jetpack Compose (BOM 2024.12.01), OkHttp, kotlinx.serialization, JUnit + Robolectric, `sh.calvin.reorderable:reorderable:2.4.3`.

**Spec:** `docs/superpowers/specs/2026-12-25-fase8-listas-android-design.md`

## Global Constraints

- El servidor no se toca. Endpoints: `POST /me/playlists {name}`, `PATCH /me/playlists/:id {name}`, `DELETE /me/playlists/:id`, `POST /me/playlists/:id/tracks {trackIds}` (1–500), `DELETE /me/playlists/:id/entries/:entryId`, `PUT /me/playlists/:id/order {entryIds}` (todas las visibles, una vez cada una), `GET /tracks/:id/radio` → `{tracks}`.
- Nombre de lista: 1–100 caracteres. Nombre nuevo: «Mi lista n.º N», con el primer N libre empezando por `existentes + 1`.
- Textos de los avisos, como en la web:
  - «Añadida a «X»» y «Añadidas N canciones a «X»»;
  - «Quitada de la lista»;
  - «Lista borrada»;
  - fallo de red: «No se ha podido guardar el cambio. Comprueba la conexión.»;
  - `ApiException`: su `message`.
- Sin conexión y en listas ajenas no se ofrece nada que cambie el servidor.
- Toda la interfaz en español, con el tono de los textos que ya hay. Cada objetivo táctil mide al menos 48 dp.
- Comandos: los tests van en `android/` con `./gradlew :app:testDebugUnitTest --tests '<clase>'`, y la compilación con `./gradlew :app:assembleDebug`.

## Review Focus

- **Arrastrar y soltar varias veces seguidas, rápido:** cada «soltar» manda su orden y el último gana. No se cruzan dos respuestas dejando la pantalla con un orden viejo. *(Test en la tarea 4: `ordenesSeguidasGanaLaUltima`.)*
- **La misma canción dos veces en una lista:** las claves de fila y el orden van por `entryId`, nunca por el id de la canción. *(Test en la tarea 4: `cancionRepetidaSeMueveSoloLaEntrada`.)*
- **Borrar una lista descargada:** su descarga se quita (`unmark("playlist:<id>")`). *(Test en la tarea 2.)*
- **Perder la red con el menú abierto o a mitad de arrastre:** el cambio falla con aviso y la lista vuelve a cargarse. Nunca se queda un orden que el servidor no tiene. *(Test en la tarea 4: `siElOrdenFallaRecargaYAvisa`.)*
- **«Añadir a lista» sin listas creadas:** el submenú enseña solo «Nueva lista», que crea la lista y añade la canción. *(Test en la tarea 3.)*

---

### Task 1: API de listas y radio

**Files:**
- Modify: `android/app/src/main/java/dev/nimex/omniplayer/api/LibraryApi.kt`
- Modify: `android/app/src/main/java/dev/nimex/omniplayer/api/OmniApi.kt`
- Modify: `android/app/src/main/java/dev/nimex/omniplayer/downloads/Downloads.kt` (`DownloadControls` gana `refreshIfMarked`)
- Modify: `android/app/src/test/java/dev/nimex/omniplayer/ui/Fakes.kt` (`FakeLibraryApi`, `FakeDownloads`)
- Modify: `android/app/src/test/java/dev/nimex/omniplayer/ui/ScreensTest.kt` (`SampleLibrary`)
- Test: `android/app/src/test/java/dev/nimex/omniplayer/api/OmniApiTest.kt`

**Interfaces:**
- Produces, en `LibraryApi`:
  ```kotlin
  suspend fun createPlaylist(name: String): Playlist
  suspend fun renamePlaylist(id: String, name: String): Playlist
  suspend fun deletePlaylist(id: String)
  suspend fun addToPlaylist(id: String, trackIds: List<String>): PlaylistDetail
  suspend fun removeFromPlaylist(id: String, entryId: Long): PlaylistDetail
  suspend fun reorderPlaylist(id: String, entryIds: List<Long>): PlaylistDetail
  suspend fun radio(trackId: String): List<Track>
  ```
- Produces, en `DownloadControls`: `suspend fun refreshIfMarked(key: String)` (ya implementado en `Downloads`; se marca `override`).
- Produces, en las clases falsas:
  - `FakeLibraryApi` apunta las llamadas como `"createPlaylist:<name>"`, `"renamePlaylist:<id>:<name>"`, `"deletePlaylist:<id>"`, `"addToPlaylist:<id>:<ids,…>"`, `"removeFromPlaylist:<id>:<entryId>"`, `"reorderPlaylist:<id>:<ids,…>"` y `"radio:<trackId>"`. Tiene `var myLists: List<Playlist>`, que devuelve `playlists()`. Las operaciones que devuelven una lista devuelven `playlistDetail` modificado como haría el servidor.
  - `FakeDownloads` apunta `refreshes: MutableList<String>`.

- [ ] **Step 1: Tests de `OmniApi` que fallan** (el mismo estilo que los de `OmniApiTest`, con `MockWebServer`):
  - `crearListaHacePostConElNombre`: método `POST`, ruta `/api/v1/me/playlists`, cuerpo `{"name":"Mi lista n.º 1"}`. Devuelve el `Playlist` de `{"playlist":{…}}`.
  - `reordenarMandaLosEntryIds`: `PUT /api/v1/me/playlists/pl1/order` con cuerpo `{"entryIds":[3,1,2]}`. Devuelve un `PlaylistDetail`.
  - `quitarEntradaHaceDelete`: `DELETE /api/v1/me/playlists/pl1/entries/7`.
  - `borrarListaAceptaUn204SinCuerpo`: `DELETE /api/v1/me/playlists/pl1`, con respuesta 204 y sin cuerpo; no lanza excepción.
  - `radioDevuelveLasCanciones`: `GET /api/v1/tracks/t1/radio`.
- [ ] **Step 2:** `./gradlew :app:testDebugUnitTest --tests 'dev.nimex.omniplayer.api.OmniApiTest'`. Esperado: no compila o falla.
- [ ] **Step 3:** Implementar en `OmniApi` con los helpers que ya existen (`post`, `send`, `request`, `PlaylistEnv`, `PlaylistSummaryEnv` y `TracksEnv`). `PATCH` y `PUT` siguen el patrón de `setPlaylistPublic`. Añadir los métodos nuevos a `FakeLibraryApi` y `SampleLibrary`, y `refreshIfMarked` a `FakeDownloads`.
- [ ] **Step 4:** Ejecutar el mismo comando y después toda la suite: `./gradlew :app:testDebugUnitTest`. Esperado: todo PASS.
- [ ] **Step 5: Commit** — `Android: API de edición de listas y radio`

### Task 2: `Playlists`, las acciones compartidas

**Files:**
- Create: `android/app/src/main/java/dev/nimex/omniplayer/playlists/Playlists.kt`
- Modify: `android/app/src/main/java/dev/nimex/omniplayer/AppGraph.kt` (instancia perezosa, y `reset()` junto a `likes.reset()`)
- Modify: `android/app/src/main/java/dev/nimex/omniplayer/ui/UiDeps.kt` (`val playlists: Playlists` y `val radio: (Track) -> Unit`)
- Modify: `android/app/src/main/java/dev/nimex/omniplayer/ui/OmniAppUi.kt` (los pasa a `UiDeps`)
- Modify: `ScreensTest.deps(...)` (construye un `Playlists` con `SampleLibrary`)
- Test: `android/app/src/test/java/dev/nimex/omniplayer/playlists/PlaylistsTest.kt`

**Interfaces:**
- Consumes: los métodos de la tarea 1 y `DownloadControls.refreshIfMarked/unmark`.
- Produces:
  ```kotlin
  fun nextPlaylistName(existing: List<Playlist>): String
  class Playlists(api: LibraryApi, downloads: DownloadControls, messages: Messages) {
      val mine: StateFlow<List<Playlist>>
      suspend fun refresh()
      suspend fun create(name: String? = null): Playlist?          // null si falla (ya avisado)
      suspend fun addTracks(id: String, name: String, tracks: List<Track>): PlaylistDetail?
      suspend fun removeEntry(id: String, entryId: Long): PlaylistDetail?
      suspend fun reorder(id: String, entryIds: List<Long>): PlaylistDetail?
      suspend fun rename(id: String, name: String): Boolean
      suspend fun delete(id: String): Boolean
      fun reset()                                                  // al cerrar sesión: mine = vacío
  }
  ```
  - Todas las operaciones que cambian algo llaman después a `refresh()`.
  - `addTracks`, `removeEntry` y `reorder` llaman a `downloads.refreshIfMarked("playlist:$id")`, sin que un fallo ahí cuente como fallo de la operación.
  - `delete` llama a `downloads.unmark("playlist:$id")`.
  - Los errores (menos `CancellationException`) se avisan con los textos de las Global Constraints, y la operación devuelve `null` o `false`.
  - En `OmniAppUi`, `radio` hace `graph.appScope.launch { api.radio(t.id) }` y luego `play(tracks, 0, false, true)`. Si falla, avisa con el mismo texto de fallo de red.

- [ ] **Step 1: Tests que fallan:**
  - `nombreNuevoUsaElPrimerNumeroLibre`: sin listas → «Mi lista n.º 1». Con «Mi lista n.º 2» → «Mi lista n.º 3». Con [«A», «Mi lista n.º 3»] → «Mi lista n.º 4».
  - `crearSinNombreUsaElSiguienteYRefresca`: las llamadas contienen `createPlaylist:Mi lista n.º 1`, seguida de `playlists`.
  - `anadirUnaAvisaEnSingularYVariasEnPlural`: el texto del aviso es exactamente «Añadida a «L»» o «Añadidas 2 canciones a «L»». En los dos casos, `refreshes` contiene `playlist:pl1`.
  - `borrarQuitaLaDescargaYAvisa`: `unmarks` contiene `playlist:pl1` y sale el aviso «Lista borrada».
  - `sinRedAvisaYDevuelveNull`: con `api.failing = true`, `create()` devuelve null y avisa con «No se ha podido guardar el cambio. Comprueba la conexión.».
  - `errorDelServidorEnsenaSuMensaje`: la falsa lanza `ApiException(400, "El nombre es demasiado largo.")` y el aviso es ese mensaje.
- [ ] **Step 2:** `./gradlew :app:testDebugUnitTest --tests 'dev.nimex.omniplayer.playlists.PlaylistsTest'`. Esperado: FAIL.
- [ ] **Step 3:** Implementar `Playlists` y conectarlo en `AppGraph`, `UiDeps` y `OmniAppUi`.
- [ ] **Step 4:** Esa clase de test y después la suite completa. Esperado: PASS.
- [ ] **Step 5: Commit** — `Android: acciones de listas compartidas`

### Task 3: El «⋯» de canción

**Files:**
- Create: `android/app/src/main/java/dev/nimex/omniplayer/ui/components/TrackMenu.kt`
- Create: `android/app/src/main/java/dev/nimex/omniplayer/ui/components/AddToPlaylistSheet.kt`
- Modify: `android/app/src/main/java/dev/nimex/omniplayer/ui/components/TrackRow.kt`
- Modify: `android/app/src/main/java/dev/nimex/omniplayer/ui/components/OmniIcons.kt` (iconos `DragHandle`, `Radio`, `PlaylistAdd`, `Album`, `Artist`, `Edit`, `Delete`, `ArrowUp`, `ArrowDown` y `Add`, con trazados de Material Symbols como los que ya hay)
- Modify: `ui/collection/CollectionScreen.kt`, `ui/artist/ArtistScreen.kt`, `ui/search/SearchScreen.kt`, `ui/profile/ProfileScreen.kt` y `ui/Nav.kt` (callbacks `onOpenAlbum` y `onOpenArtist` donde falten)
- Test: `android/app/src/test/java/dev/nimex/omniplayer/ui/components/TrackMenuTest.kt`, y casos nuevos en `ScreensTest`

**Interfaces:**
- Consumes: `UiDeps.playlists` y `UiDeps.radio` (tarea 2), y `deps.connectivity.online`.
- Produces:
  ```kotlin
  data class MenuOption(val label: String, val icon: ImageVector, val enabled: Boolean = true,
                        val danger: Boolean = false, val onClick: () -> Unit)
  /** Opciones comunes, en este orden: Iniciar radio, Ir al álbum, Ir al artista, Descargar. */
  fun trackOptions(track: Track, online: Boolean, downloaded: Boolean,
                   onRadio: (Track) -> Unit, onOpenAlbum: ((String) -> Unit)?, onOpenArtist: ((String) -> Unit)?,
                   onDownload: ((Track) -> Unit)?): List<MenuOption>
  @Composable fun AddToPlaylistSheet(tracks: List<Track>, onDismiss: () -> Unit)
  ```
  - Sin red, `trackOptions` devuelve solo «Ir al álbum» e «Ir al artista».
  - Con `onOpenAlbum`/`onOpenArtist` a null (en la pantalla del álbum o del artista), esa opción no sale.
  - «Descargar esta canción» sale desactivada como «Ya está descargada» si `downloaded`.
  - `TrackRow` cambia `onDownload: (() -> Unit)?` por `options: List<MenuOption>` y `addToPlaylist: Boolean`. Si `addToPlaylist`, el menú empieza por «Añadir a lista» y abre `AddToPlaylistSheet(listOf(track))`. Sin opciones, no hay «⋯».
  - `AddToPlaylistSheet` es un `ModalBottomSheet` con «Nueva lista» y, debajo, `playlists.mine`. Al abrirse llama a `refresh()`. Al elegir: `create()` (si es nueva) y luego `addTracks`, y se cierra.

- [ ] **Step 1: Tests que fallan:**
  - `TrackMenuTest.conRedEstanTodasEnOrden`: las etiquetas son [«Iniciar radio», «Ir al álbum», «Ir al artista», «Descargar esta canción»].
  - `sinRedSoloNavegar`: [«Ir al álbum», «Ir al artista»].
  - `enElAlbumNoSaleIrAlAlbum`.
  - `descargadaSaleDesactivada`: «Ya está descargada» con `enabled == false`.
  - `ScreensTest.anadirALaPrimeraListaCreaUna`: con `myLists` vacía, abrir el «⋯» de una canción, pulsar «Añadir a lista» y luego «Nueva lista». Las llamadas son `createPlaylist:Mi lista n.º 1` y luego `addToPlaylist:…:<id>`.
- [ ] **Step 2:** Ejecutar esas dos clases de test. Esperado: FAIL.
- [ ] **Step 3:** Implementar y pasar las opciones en cada pantalla:
  - `CollectionScreen`: en el álbum, sin «Ir al álbum»;
  - `ArtistScreen`: sin «Ir al artista»;
  - `SearchScreen` y `ProfileScreen`: todas las opciones.
  - `Nav.kt` pasa `openAlbum` y `openArtist` a las pantallas que no los tenían.
- [ ] **Step 4:** Toda la suite y `./gradlew :app:assembleDebug`. Esperado: PASS y BUILD SUCCESSFUL.
- [ ] **Step 5: Commit** — `Android: el «⋯» de canción con listas, radio y navegación`

### Task 4: Editar una lista en `CollectionViewModel`

**Files:**
- Modify: `android/app/src/main/java/dev/nimex/omniplayer/ui/collection/CollectionViewModel.kt`
- Modify: `android/app/src/main/java/dev/nimex/omniplayer/ui/collection/CollectionScreen.kt` (pasa `deps.playlists` al constructor)
- Test: `android/app/src/test/java/dev/nimex/omniplayer/ui/collection/PlaylistViewModelTest.kt`

**Interfaces:**
- Consumes: `Playlists` (tarea 2). El constructor de `CollectionViewModel` gana `playlists: Playlists? = null` (null en los tests que no lo usan).
- Produces, en `CollectionState`:
  - `entries: List<PlaylistEntry>` (vacía fuera de las listas);
  - `artistId: String?` (solo en álbumes);
  - `val editable: Boolean get() = kind == PLAYLIST && mine && !offline && error == null`. Como `kind` no está en el estado, se guarda `isPlaylist: Boolean`.
- Produces, en el ViewModel:
  ```kotlin
  fun move(from: Int, to: Int)          // solo en pantalla, mientras se arrastra
  fun commitOrder()                     // al soltar: manda el orden actual si cambió
  fun moveBy(index: Int, delta: Int)    // Subir (-1) / Bajar (+1): move + commitOrder
  fun removeEntry(entryId: Long)
  fun rename(name: String)
  fun delete(onDeleted: () -> Unit)
  ```
  - `tracks` sigue siendo `entries.map { it.track }` en las listas, para que reproducir no cambie.
  - Cada `commitOrder` lleva un número de versión. La respuesta de una orden antigua no pisa el estado si ya se ha mandado otra después.
  - Si falla, se vuelve a cargar la lista con `load()`. `Playlists` ya ha avisado.

- [ ] **Step 1: Tests que fallan** (con `playlistDetail` de tres entradas, ids 1, 2 y 3):
  - `moverYSoltarMandaElOrdenUnaVez`: `move(0,2)`, `move(2,1)` y `commitOrder()`. Hay una sola llamada `reorderPlaylist:pl1:2,1,3`.
  - `soltarSinCambiosNoLlama`.
  - `cancionRepetidaSeMueveSoloLaEntrada`: las entradas 1 y 3 son de la misma canción `t1`. `moveBy(2,-1)` manda `1,3,2`.
  - `ordenesSeguidasGanaLaUltima`: la falsa responde la primera orden después de la segunda (con un `CompletableDeferred`, como `likeGate`). Al final, `entries` está en el orden de la segunda.
  - `siElOrdenFallaRecargaYAvisa`: con `failingOn += "reorderPlaylist"`, después de `commitOrder` hay una llamada nueva a `playlist:pl1` y el estado vuelve al orden del servidor.
  - `quitarEntradaLaQuitaYSiFallaVuelve`.
  - `listaAjenaNoEsEditable` y `sinRedNoEsEditable`.
- [ ] **Step 2:** `./gradlew :app:testDebugUnitTest --tests 'dev.nimex.omniplayer.ui.collection.PlaylistViewModelTest'`. Esperado: FAIL.
- [ ] **Step 3:** Implementar. En `fetch()`, las listas guardan `entries` y los álbumes `artistId = album.artistId`.
- [ ] **Step 4:** Esa clase de test y la suite completa (incluidos `AlbumViewModelTest` y `LikesViewModelTest`). Esperado: PASS.
- [ ] **Step 5: Commit** — `Android: reordenar, quitar, renombrar y borrar en una lista`

### Task 5: Pantalla de lista y álbum: asa, menús de cabecera y diálogos

**Files:**
- Modify: `android/gradle/libs.versions.toml` (`reorderable = "2.4.3"` y `reorderable = { module = "sh.calvin.reorderable:reorderable", version.ref = "reorderable" }`)
- Modify: `android/app/build.gradle.kts` (`implementation(libs.reorderable)`)
- Modify: `android/app/src/main/java/dev/nimex/omniplayer/ui/collection/CollectionScreen.kt`
- Create: `android/app/src/main/java/dev/nimex/omniplayer/ui/components/NameDialog.kt` (campo de texto, de 1 a 100 caracteres, con «Guardar» y «Cancelar», en el estilo de `EditProfileDialog`)
- Test: casos nuevos en `ScreensTest`

**Interfaces:**
- Consumes: el estado y las funciones de la tarea 4, `MenuOption`/`TrackRow` y `AddToPlaylistSheet` (tarea 3).
- Produces: `TrackRow` gana `dragHandle: (@Composable () -> Unit)? = null`, que se pinta a la derecha del «⋯».

- [ ] **Step 1: Tests que fallan:**
  - `listaMiaTieneAsasYMenuDeCabecera`: hay nodos con `contentDescription` «Mover Canción t1». La cabecera tiene «Más opciones de la lista» con «Cambiar nombre» y «Borrar lista».
  - `listaAjenaNoTieneAsas` y `sinRedNoTieneAsas`.
  - `borrarListaPideConfirmacionYVuelveAtras`: el texto del diálogo es «Se borrará «X». Las canciones siguen en tu biblioteca.». Al confirmar, hay llamada `deletePlaylist:pl1` y se llama a `onBack`.
  - `albumTieneAnadirAUnaListaEIrAlArtista`.
- [ ] **Step 2:** Ejecutar `ScreensTest`. Esperado: FAIL.
- [ ] **Step 3:** Implementar:
  - En la `LazyColumn`: `rememberReorderableLazyListState(listState) { from, to -> vm.move(…) }` y `ReorderableItem(key = entryId)`. Las claves de las filas de lista son `entry.id`; en álbum y me gusta se mantienen las de ahora.
  - El asa usa `Modifier.draggableHandle(onDragStopped = { vm.commitOrder() })`. Tiene 48 dp y `contentDescription` «Mover ${title}».
  - Cada fila ofrece a TalkBack `customActions` «Subir» y «Bajar».
  - En el «⋯» de las filas editables, además de las opciones comunes, van «Subir» (desactivada en la primera), «Bajar» (desactivada en la última) y «Quitar de esta lista» (`danger`).
  - El «⋯» de la cabecera va en el `extra` de `CollectionHeader`:
    - lista editable: «Cambiar nombre» (abre `NameDialog`) y «Borrar lista» (abre `ConfirmDialog`);
    - álbum con red: «Añadir a una lista» (abre `AddToPlaylistSheet(s.tracks)`) e «Ir al artista».
  - `CollectionScreen` recibe `onOpenAlbum` y `onOpenArtist` desde `AlbumScreen`, `PlaylistScreen` y `LikesScreen`.
- [ ] **Step 4:** Toda la suite y `./gradlew :app:assembleDebug`. Esperado: PASS y BUILD SUCCESSFUL. Si Gradle no resuelve la 2.4.3 con Kotlin 2.1 o Compose 1.7, parar y avisar; no cambiar de versión a ciegas.
- [ ] **Step 5: Commit** — `Android: arrastrar para reordenar y menús de lista y álbum`

### Task 6: «+» en Biblioteca y comprobación final

**Files:**
- Modify: `android/app/src/main/java/dev/nimex/omniplayer/ui/library/LibraryScreen.kt`
- Modify: `android/app/src/main/java/dev/nimex/omniplayer/ui/library/LibraryViewModel.kt` (las listas propias salen de `playlists.mine`)
- Modify: `android/app/src/main/java/dev/nimex/omniplayer/ui/Nav.kt` (`onOpenPlaylist` tras crear)
- Test: `android/app/src/test/java/dev/nimex/omniplayer/ui/library/LibraryViewModelTest.kt`, y un caso en `ScreensTest`

**Interfaces:**
- Consumes: `Playlists.mine`, `refresh()` y `create()`.
- `LibraryViewModel(api, connectivity, playlists: Playlists)`:
  - `state.playlists` sigue a `playlists.mine`;
  - `load()` llama a `playlists.refresh()` en vez de `api.playlists()`;
  - gana `fun create(onCreated: (String) -> Unit)`.

- [ ] **Step 1: Tests que fallan:**
  - `LibraryViewModelTest.crearAbreLaListaNueva`: `onCreated` recibe el id que devuelve la falsa.
  - `listaCreadaApareceSinRecargar`: después de `create`, `state.playlists` la incluye.
  - `ScreensTest.bibliotecaTieneCrearListaSoloConRed`: el botón «Crear lista» existe con red y no existe sin ella.
- [ ] **Step 2:** Ejecutar esas clases de test. Esperado: FAIL.
- [ ] **Step 3:** Implementar el «+» (`IconButton` con `contentDescription` «Crear lista», `OmniIcons.Add`), a la derecha del título «Biblioteca».
- [ ] **Step 4:** `./gradlew :app:testDebugUnitTest` y `./gradlew :app:assembleDebug`. Esperado: todo PASS y BUILD SUCCESSFUL.
- [ ] **Step 5: Commit** — `Android: crear listas desde Biblioteca`
- [ ] **Step 6: Comprobación en el móvil** (a mano, con Nimex):
  - crear una lista, añadir canciones desde un álbum y desde la búsqueda;
  - arrastrar con el asa, también cerca del borde para que la lista se desplace;
  - Subir y Bajar desde el «⋯»;
  - quitar una canción, renombrar la lista y borrarla;
  - en modo avión, el «⋯» solo tiene navegación y no hay asas;
  - con la lista descargada, añadir una canción: en la pantalla de Descargas aparece y se baja.
