# OmniPlayer — Diseño de la fase 2: lo tuyo, en todos tus dispositivos

Fecha: 2026-12-24. Nimex pidió «lánzate con lo que veas más sensato»: las decisiones de este documento son de
Claude, salvo la hoja de ruta, que es la acordada en la fase 1.

## Qué es y para qué

Cada persona de casa tiene sus «me gusta», sus listas y su «seguir por donde iba», guardados en el servidor y no en
el navegador, para que se vean igual en el móvil, en el PC y, más adelante, en la app de Android.

## Objetivos

- **Me gusta** en canciones, con un corazón en la barra del reproductor, en el reproductor ampliado y en el menú de
  cada canción. Una lista fija «Tus me gusta», la más reciente primero, arriba en «Tu biblioteca».
- **Listas propias**: crear, renombrar, borrar, añadir canciones (desde el menú de una canción o de un álbum),
  quitarlas y cambiarlas de orden. Portada en mosaico con las cuatro primeras carátulas.
- **Seguir por donde iba**: la cola, la canción, el segundo, el aleatorio y la repetición se guardan en el servidor.
  Al abrir OmniPlayer en cualquier dispositivo sin nada sonando, aparece lo último en la barra, en pausa y en ese
  segundo; basta con darle a ▶.

## No objetivos

- Guardar álbumes o artistas como favoritos: ya son todos de tu biblioteca, y su identificador sale de las etiquetas,
  que cambiarán en la fase 4. Solo las canciones tienen un identificador estable (sale del audio).
- Compartir listas entre personas, listas colaborativas o públicas.
- Control remoto de otro dispositivo («Spotify Connect») ni sincronización en tiempo real mientras dos dispositivos
  suenan a la vez: gana el último que guarde.
- Arrastrar para ordenar: se ordena con «Subir» / «Bajar» en el menú de cada canción de la lista. Arrastrar puede
  llegar después sin cambiar la API.

## Antiobjetivos

- Que una persona vea o toque los me gusta, las listas o la cola de otra.
- Perder una lista o los me gusta cuando una canción deja de estar disponible: la entrada se conserva y vuelve a
  aparecer si el archivo vuelve; mientras tanto no se muestra.
- Que al abrir la app empiece a sonar sola (los navegadores lo bloquean y molestaría).
- Que guardar la posición gaste datos o batería: como mucho una petición cada 15 s mientras suena, y una al pausar,
  cambiar de canción o cerrar.

## Cómo

Tablas nuevas (migración 2), borradas en cascada con el usuario:

- `likes (user_id, track_id, liked_at)`, clave `(user_id, track_id)`.
- `playlists (id, user_id, name, created_at, updated_at)` y
  `playlist_entries (id, playlist_id, track_id, position, added_at)`. Una canción puede repetirse en una lista;
  por eso se quitan y ordenan entradas, no canciones.
- `playback (user_id PRIMARY KEY, track_ids JSON, order JSON, idx, position_ms, shuffle, repeat, device, updated_at)`.
  Hasta 1000 canciones en la cola.

API, todo bajo la sesión del usuario (`/me/...`), descrita en `api/openapi.yaml`:

- `GET /me/likes` (ids, para pintar corazones), `GET /me/likes/tracks`, `PUT` y `DELETE /me/likes/{trackId}`.
- `GET` y `POST /me/playlists`; `GET`, `PATCH` (nombre) y `DELETE /me/playlists/{id}`;
  `POST /me/playlists/{id}/tracks` (añadir al final); `DELETE /me/playlists/{id}/entries/{entryId}`;
  `PUT /me/playlists/{id}/order` (la lista completa de entradas en su nuevo orden).
- `GET` y `PUT /me/playback`. El `GET` devuelve las canciones completas que siguen disponibles; si alguna ya no lo
  está, se quita de la cola ajustando la posición.

Web: un menú «⋯» por canción (Me gusta, Añadir a lista, Ir al álbum, Ir al artista y, en una lista, Subir, Bajar y
Quitar), corazón en el reproductor, «Tus me gusta» y las listas en «Tu biblioteca» (con la pastilla «Listas»), la
página de lista con la misma cabecera que un álbum, y «Añadir a lista» en la página del álbum.

## Queda a criterio de quien lo construya

Textos exactos, iconos, cada cuánto se vuelve a pedir el estado al volver a la pestaña.
