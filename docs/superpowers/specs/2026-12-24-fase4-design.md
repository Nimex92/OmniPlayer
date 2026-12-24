# Fase 4: descargar al darle al play

Fecha: 2026-12-24. Aprobado por Nimex («Aprobado, adelante»).

## Para qué

Nimex quiere que, si busca una canción que no tiene, al darle al ▶ OmniPlayer la descargue de YouTube y la ponga a sonar,
quedando en la biblioteca. Sustituye a «La quiero» y la lista de deseos. Uso familiar, en su servidor.

## Decisiones de Nimex

- Se descarga al darle al ▶, **nunca al buscar**.
- **Solo los administradores** descargan. El resto ve igual lo de fuera y el ▶ les pone el fragmento de 30 s.
- La lista de deseos y «La quiero» desaparecen (la tabla se borra).

## Objetivos

- Buscador: sección «Fuera de tu biblioteca» con canciones de Deezer que no tienes.
- ▶ en una canción de fuera (buscador y páginas de Descubre): descarga, etiqueta, coloca y suena.
- «Borrar de la biblioteca» (menú ⋯) solo para lo descargado por OmniPlayer, con confirmación.
- Admin › Descargas: qué, quién, cuándo, de qué vídeo; borrar.
- yt-dlp al día solo.

## Fuera de alcance

- Identificar con IA los archivos sin etiquetas (fase aparte, después).
- Descargar álbumes enteros, listas o desde enlaces pegados.

## Lo que sería un fracaso aunque funcione

- Tocar, mover o sobrescribir un archivo que no haya creado OmniPlayer.
- Descargar al teclear, o duplicar una canción que ya está.
- Bajar un directo, un karaoke o una versión cuando se pidió la original.
- Que un usuario no administrador pueda descargar o borrar.
- Que las pruebas salgan a internet.

## Restricciones

- A Deezer va además lo que se escribe en el buscador (con pausa mientras se escribe), de todos los usuarios.
- Calidad de YouTube (~128 kbps AAC): por debajo de los FLAC, aceptado.
- Se reutiliza `placeUpload` (lectura de etiquetas, duplicados, `Artista/Álbum/`).

## Enfoques

1. **yt-dlp dentro del contenedor de la API, con cola en el servidor (elegido).**
2. Contenedor aparte para descargas: más piezas para un uso pequeño.
3. spotDL: exige clave de Spotify (no se toca la cuenta de Nimex).
4. Bajar de Deezer directamente: necesita cuenta y es piratear su servicio de pago.

## Diseño

- **Elegir el vídeo** (`pickVideo`): `ytsearch8:"artista - título"`. Solo candidatos con duración a ±7 s de la de Deezer.
  Puntos: canal «… - Topic» +3, canal con el nombre del artista o «VEVO» +2, «official audio» +1; −5 por cada palabra de
  {live, directo, en vivo, cover, karaoke, remix, sped up, slowed, nightcore, instrumental, 8d, reverb, acoustic} que esté
  en el vídeo y no en el título pedido; desempate por menor diferencia de duración. Sin candidato válido: falla con motivo.
- **Descargar**: `-f bestaudio[ext=m4a]/bestaudio` y, si no es m4a, convertir a m4a AAC 192k con ffmpeg. `--no-playlist`,
  progreso con `--newline --progress-template`. Con Node como intérprete de JS (`--js-runtimes node`).
- **Etiquetar** con ffmpeg (sin recodificar): título, artista, artista del álbum, álbum, pista, disco, año, portada (de
  Deezer). Luego `placeUpload` lo coloca. Si ya existe (mismo audio), se usa el existente.
- **Cola**: una descarga cada vez; pedir la misma canción dos veces devuelve el mismo trabajo. Estados `queued`,
  `searching`, `downloading` (con progreso), `tagging`, `done` (con la canción) y `failed` (con motivo legible).
- **Tabla `downloads`** (migración 4): id, deezer_track_id, track_id, path, youtube_id, user_id, created_at, status,
  error. Migración 4 borra `wishlist`.
- **Rutas**: `GET /discover/search?q=` (todos; quita lo que ya tienes: por descarga previa o por artista + título
  normalizados), `POST /downloads {deezerTrackId}` (admin) → trabajo, `GET /downloads/:id` (admin),
  `GET /admin/downloads`, `DELETE /admin/downloads/:id` (borra el archivo y la canción). `ExternalTrack` cambia
  `inWishlist` por `trackId` (la canción de la biblioteca si ya está).
- **Borrar**: solo la ruta guardada en `downloads`, que debe estar dentro de la carpeta de música; después la canción
  deja de estar disponible.
- **yt-dlp al día**: el binario vive en `DATA_DIR/bin/yt-dlp` (copiado del de la imagen la primera vez); `yt-dlp -U` al
  arrancar y cada 24 h; si una descarga falla por un error de YouTube, se actualiza y se reintenta una vez.
  `YTDLP_BIN` permite otro (las pruebas usan uno falso).
- **Web**: sección del buscador; el ▶ de lo de fuera descarga (admin) o pone el fragmento (resto); la fila muestra el
  progreso y al acabar suena; «Borrar de la biblioteca» en el menú; página Admin › Descargas.
