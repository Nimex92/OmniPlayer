# Fase 4.5: videoclips

Fecha: 2026-12-24. Enfoque A elegido por Nimex («Sí, la A, adelante»). Va antes de la app de Android (fase 5), para
que la app lo tenga desde el principio.

## Para qué

Como en Spotify con algunas canciones: al abrir el reproductor en grande se ve el videoclip de la canción, sincronizado
con la música, en lugar de la portada. Ya bajamos de YouTube, así que también podemos bajar el clip.

## Decisiones de Nimex

- Solo para las canciones que se descarguen desde ahora (no las 820 de siempre; el espacio no es problema —
  `/srv/media` tiene 2,1 TB libres—, así que podría ampliarse más adelante).
- Enfoque A: el clip se guarda en el servidor, sin sonido, y se reproduce en sincronía con el audio de la biblioteca.

## Objetivos

- Tras descargar una canción, buscar y bajar su videoclip oficial (720p H.264, sin sonido) en segundo plano: la canción
  ya suena mientras tanto.
- Sincronía: el desfase entre el clip y el archivo se calcula comparando su sonido; el vídeo se coloca con ese desfase.
- En el reproductor en grande (escritorio y móvil) el vídeo sustituye a la portada; sin clip, la portada como ahora.
- Borrar una descarga borra también su clip.

## Fuera de alcance

- Clips para la biblioteca de siempre (más adelante, si Nimex quiere).
- Vídeo en el minirreproductor, en la pantalla de bloqueo o en Android Auto.
- Elegir otro clip a mano.

## Lo que sería un fracaso aunque funcione

- Un vídeo que no es de esa canción (otra canción, un directo, una versión) o que va desfasado.
- Que bajar el clip retrase que suene la canción.
- Tocar la carpeta de música (los clips van en `DATA_DIR/videos`, fuera de lo que ve Jellyfin).
- Gastar datos del móvil en vídeo sin verlo.

## Enfoques

1. **A (elegido):** guardar el clip sin sonido y sincronizarlo con el audio propio.
2. B: incrustar YouTube: anuncios, YouTube ve lo que se escucha, sincronía difícil. Descartado.
3. C: bucle corto tipo «Canvas»: no es el videoclip. Descartado.

## Diseño

- **Elegir el clip:** búsqueda aparte `ytsearch8:"artista - título official video"`. Candidatos con duración entre
  −5 s y +90 s de la canción (los clips traen intros). Puntos: «official video / music video / videoclip» +3, canal del
  artista o VEVO +2, «visualizer / lyric / letra / audio» −4, y las mismas palabras de versión que en la fase 4 (−5).
  Se prueban, en orden, hasta 3 candidatos con puntuación ≥ 0.
- **Comprobar que es la misma grabación y calcular el desfase:** se baja el audio del candidato (formato 140, ~3 MB) y
  se compara con el archivo de la biblioteca: los dos a mono 2 kHz con ffmpeg, envolvente de energía cada 20 ms, y
  correlación cruzada normalizada buscando un desfase de −10 a +90 s. Si el pico < 0,5 (umbral a ajustar con casos
  reales), no es la misma grabación: se prueba el siguiente; si ninguno sirve, la canción se queda sin clip.
- **Bajar el vídeo:** `-f 136/bv*[height<=720][vcodec^=avc1][ext=mp4]` (H.264 sin sonido; lo reproduce el iPhone sin
  convertir), en `DATA_DIR/videos/<trackId>.mp4` con faststart. ~20 MB por canción.
- **Datos:** tabla `videos (track_id PK, youtube_id, path, offset_ms, width, height, bytes, created_at)` y
  `downloads.video_status` (`pending | searching | done | none | failed`). `Track.hasVideo` en la API.
- **Cola:** la del vídeo va detrás de las descargas de canciones (una cosa cada vez; una canción nueva pasa delante
  de los clips pendientes). Al arrancar, se ponen en cola los clips que falten de canciones ya descargadas (así
  «Out Of Control» también tendrá el suyo).
- **Servir:** `GET /tracks/:id/video` con Range (usuarios con sesión).
- **Reproducir:** en la vista «Reproduciendo», `<video muted playsinline>` con
  `currentTime = audio.currentTime + offset`; se corrige si se desvía más de 0,3 s, y sigue pausas, saltos y cambios de
  canción. Mientras el desfase deja el vídeo fuera de rango (antes de empezar o después de acabar), se ve la portada.
  El vídeo solo se carga con esa vista abierta (no gasta datos si no lo ves).
- **Ajuste** «Videoclips» (sí/no) junto a la calidad, guardado en el dispositivo, por si se quiere ahorrar datos.
- **Admin › Descargas:** dice si la canción tiene clip («Con videoclip», «Sin videoclip», «Buscando videoclip…»).

## Decisiones que tomé yo

- 720p y no 1080p: un tercio del tamaño y de los datos; en un móvil apenas se nota.
- Comprobar por el sonido en vez de fiarse del título: es lo que evita poner el clip de otra canción o desfasado.
- El clip no se re-codifica ni se recorta: se guarda tal cual y el desfase se aplica al reproducir.
- Ajuste «Videoclips» activado por defecto.

## Cambio tras la prueba real (2026-12-24)

Con clips reales de YouTube, un único desfase no bastaba: el clip oficial de «Bring Me to Life» tiene imágenes
añadidas a mitad (el desfase pasa de 6,8 s a 11,4 s y a 12,8 s) y su encaje global daba 0,13, así que se habría
descartado. Ahora la canción se compara por tramos de 10 s:

- Cada tramo busca su desfase en el clip (−10 a +90 s). Cuenta si su correlación es ≥ 0,4, coincide (±60 ms) con un
  tramo vecino y no se aleja más de 30 s del desfase del tramo seguido más largo (eso último descarta estribillos o
  bucles que se repiten más adelante, como pasaba con «Get Lucky»).
- `score` = parte de los tramos que cuentan; se acepta con ≥ 0,6 (era 0,5: el clip original de Nena Daconte se coló con 0,50 en la versión de Miki Martz). En la prueba (6 canciones, 18 candidatos): clips
  buenos 0,69–1,00; otras versiones o montajes 0,00–0,39; el clip de otra canción, 0,00 siempre.
- La tabla guarda `sync` (JSON `[{atMs, offsetMs}]`, un punto por cada cambio de desfase) además de `offset_ms` (el
  primero). La API da `Track.videoSync` y la web aplica el desfase del tramo en que está la canción
  (`src/api/videoSync.ts`, compartido con la futura app de Android).
