# Fase 8, bloque 1: listas y menú de canción en la app Android — diseño

Aprobado por Nimex el 2026-12-25.

## Por qué

La app Android se quedó en lo que tenía la fase 5. Desde entonces, la web ha ido ganando funciones y en el móvil faltan. Lo que más se nota a diario: desde la app **no se pueden gestionar las listas**. No se pueden crear, renombrar, borrar, añadirles canciones, quitarlas ni reordenarlas. Además, el «⋯» de una canción solo ofrece «Descargar».

La fase 8 iguala la app con la web en el móvil, en tres bloques:

1. Listas y menú de canción (este documento).
2. Inicio, Mix, Lo más escuchado, Descubre y la búsqueda fuera de la biblioteca.
3. Reproductor: de dónde viene lo que suena, ir al artista y videoclips.

## Objetivos

- **El «⋯» de una canción**, en todas las pantallas donde sale una canción (álbum, lista, Tus me gusta, artista, búsqueda y perfil), trae estas opciones:
  - Añadir a lista. Abre un submenú con «Nueva lista» y tus listas, de la última que tocaste a la más antigua.
  - Iniciar radio.
  - Ir al álbum.
  - Ir al artista.
  - Descargar esta canción (ya existe).

  En la pantalla del álbum no sale «Ir al álbum». En la del artista no sale «Ir al artista».
- **En una lista tuya:**
  - Cada canción lleva un asa (≡) a la derecha para **arrastrarla** a otra posición.
  - El «⋯» de cada canción añade «Subir», «Bajar» y «Quitar de esta lista».
  - La cabecera lleva un «⋯» con «Cambiar nombre» y «Borrar lista».
- **En un álbum:** la cabecera lleva un «⋯» con «Añadir a una lista» (todas sus canciones) e «Ir al artista».
- **En Biblioteca:** un «+» junto al título crea «Mi lista n.º N» (el primer número libre, como en la web) y la abre.
- **Avisos** («Añadida a "X"», «Quitada de la lista», «Lista borrada»…) con los mismos textos que la web, en la franja de avisos que ya existe (`Messages`).
- **Descargas al día:** si una lista descargada en el móvil cambia desde la app, su descarga se pone al día en ese momento. Si cambia desde la web, se pone al día como hasta ahora: al abrir la app o en la sincronización de cada 6 horas.

## Fuera de este bloque

- «Borrar de la biblioteca» (solo para administradores). Irá con la administración, porque la cuenta que ven las pantallas (`Account`) todavía no guarda el rol.
- Indicar de dónde viene lo que suena («Reproduciendo desde la radio de…»). Va en el bloque 3; la radio simplemente se pone a sonar.
- Editar listas sin conexión y guardar los cambios para mandarlos luego.
- Cambios en el servidor. Ya tiene todo lo necesario.

## Lo que no puede pasar

- Que una lista se quede desordenada en el servidor porque se mandó un orden a medias o varios órdenes cruzados mientras se arrastraba.
- Que el orden que se ve en pantalla no coincida con el del servidor sin que se note. Si el servidor rechaza el orden, la lista se vuelve a cargar y sale un aviso.
- Que se vean opciones de edición en una lista de otra persona, o sin conexión.
- Que borrar una lista deje en el móvil su descarga huérfana.
- Romper el funcionamiento sin conexión: sin red, el «⋯» solo enseña Ir al álbum e Ir al artista. Lo demás no aparece.

## Enfoques considerados (arrastrar para reordenar)

- **Subir / Bajar en el «⋯», como en la web.** Es lo más barato, pero lento en el móvil para mover una canción muchas posiciones. Descartado como única forma; se queda como alternativa accesible.
- **Asa con la librería Reorderable (`sh.calvin.reorderable`)**. **Elegido por Nimex.** Versión 2.4.3: pide Compose 1.7, la del BOM `2024.12.01`. Ya resuelve el desplazamiento automático junto al borde, la animación de las demás filas, el arrastre desde el asa y la respuesta táctil. Es la primera dependencia de interfaz de terceros además de Coil.
- **Asa escrita a mano** con `detectDragGestures`. Sin dependencias, pero son 150–200 líneas, con fallos probables en el desplazamiento automático. Descartado.

## Cómo funciona

### Acciones de listas, compartidas

Las operaciones sobre listas se reúnen en una clase `Playlists` en `UiDeps`, igual que `Likes`. Hace lo mismo que `usePlaylistActions` de la web: `create(name?)`, `addTracks(playlistId, tracks)`, `removeEntry(playlistId, entryId)`, `reorder(playlistId, entryIds)`, `rename(id, name)` y `delete(id)`. También expone la lista de tus listas (`mine: StateFlow<List<Playlist>>`), que se usa en el submenú «Añadir a lista». Esa lista se vuelve a pedir tras cada cambio y al abrir el submenú. Así el submenú, la Biblioteca y la pantalla de la lista ven lo mismo.

- **API:** `LibraryApi` gana `createPlaylist`, `renamePlaylist`, `deletePlaylist`, `addToPlaylist`, `removeFromPlaylist`, `reorderPlaylist` y `radio(trackId)`. Usa los endpoints `/me/playlists…` y `/tracks/:id/radio` que ya usa la web. Las respuestas que devuelven la lista completa (`PlaylistDetail`) se aprovechan para dejar la pantalla al día sin pedirla otra vez.
- **Descargas:** después de añadir, quitar o reordenar en una lista, `Playlists` llama a `refreshIfMarked("playlist:<id>")`. Al borrar una lista, quita su descarga con `unmark`. Para eso, `DownloadControls` tiene que exponer `refreshIfMarked`, que ahora solo está en `Downloads`.
- **Errores:** igual que en el resto de la app: un aviso «No se ha podido … Comprueba la conexión.» o el mensaje del servidor, y la pantalla vuelve a su estado anterior.

### El «⋯» de una canción

`TrackRow` deja de recibir solo `onDownload` y pasa a recibir la lista de opciones que le toca, calculada por quien la pinta. Un componente común, `TrackMenu`, monta esas opciones con `DropdownMenu`. El submenú «Añadir a lista» es un segundo menú, o una hoja inferior si la lista es larga; eso lo decide quien lo construya, buscando lo que se lea mejor. Las pantallas que lo usan son `CollectionScreen` (álbum, lista y Tus me gusta), `ArtistScreen`, `SearchScreen` y `ProfileScreen`.

- **Ir al álbum / Ir al artista** navegan con `Routes.album` y `Routes.artist`. Las pantallas que ahora no reciben esos callbacks los reciben desde `Nav.kt`.
- **Iniciar radio** pide `/tracks/:id/radio` y la pone a sonar con `deps.play(tracks, 0, false, true)`. Si suena en otro dispositivo, `play` ya se encarga de mandarla allí.

### Pantalla de una lista tuya

- Las canciones se pintan con el `ReorderableItem` de la librería, dentro de la `LazyColumn` que ya existe. El asa (≡, 48 dp) es la única zona de arrastre: tocar la fila sigue reproduciendo.
- Mientras se arrastra, solo cambia el orden en pantalla. **Al soltar** se manda una sola vez `PUT /me/playlists/:id/order` con todos los `entryId` en el nuevo orden. Si el servidor lo rechaza, la lista se vuelve a cargar y sale un aviso.
- Para reordenar, el estado necesita el `entryId` de cada canción. `CollectionState` guarda `entries` (id de la entrada y canción) en las listas. Las claves de la `LazyColumn` pasan a ser el `entryId`, para que el arrastre siga a la fila correcta. Hoy la clave es índice + id de la canción.
- «Subir» y «Bajar» del «⋯» usan el mismo camino que el arrastre (moverla una posición y mandar el orden). También se ofrecen a TalkBack como acciones de la fila.
- «Quitar de esta lista» quita la fila al momento y llama al servidor. Si falla, la fila vuelve.
- «Cambiar nombre» abre un diálogo con un campo de texto, como el de editar perfil, con un máximo de 100 caracteres (el límite del servidor). «Borrar lista» abre la confirmación que ya existe (`ConfirmDialog`) con el texto de la web: «Se borrará "X". Las canciones siguen en tu biblioteca.». Al borrar, se vuelve atrás.
- **Sin conexión o en una lista ajena:** no hay asa, ni «⋯» de cabecera, ni Subir/Bajar/Quitar.

### Álbum

`CollectionState` guarda el `artistId` del álbum. El «⋯» de la cabecera reutiliza el submenú «Añadir a lista», con todas las canciones del álbum, e «Ir al artista».

### Biblioteca

El «+» va junto al título «Biblioteca». Llama a `Playlists.create()` y navega a la lista nueva. Sin conexión no aparece.

## Pruebas

- Unitarias (JUnit con un `LibraryApi` de prueba, como las que ya hay):
  - el nombre «Mi lista n.º N» elige el primer número libre;
  - `Playlists` llama al endpoint correcto y luego a `refreshIfMarked` (o a `unmark` al borrar);
  - el `CollectionViewModel` reordena, quita y deshace si falla;
  - el orden se manda una sola vez al soltar.
- De interfaz (Compose, Robolectric, donde ya se usan):
  - el «⋯» enseña las opciones correctas según la pantalla, si la lista es tuya o no, y si hay red;
  - el asa no aparece en listas ajenas ni sin red.
- El arrastre en sí se comprueba a mano en el móvil: no merece la pena simular el gesto.

## Lo que queda en manos de quien lo construya

- Si «Añadir a lista» es un submenú o una hoja inferior.
- Los iconos nuevos que falten en `OmniIcons` (asa, radio, añadir a lista, lápiz, papelera), dibujados como los que ya hay.
