# Fase 3: recomendaciones y mix

Fecha: 2026-12-24. Pedida por Nimex: «recomendaciones y un mix con las más escuchadas», también de música que no tiene.

## Para qué

Que cada persona de casa abra OmniPlayer y tenga algo que poner sin pensar: lo suyo de siempre, cosas de su biblioteca que
tiene olvidadas y artistas nuevos parecidos a los que escucha. Lo de fuera se puede escuchar 30 s y apuntar en una lista
de deseos; en la fase 4 esa lista alimentará la búsqueda en YouTube y la descarga.

## Objetivos

- **Tu mix del día**: unas 50 canciones de la biblioteca, distintas para cada usuario, que no cambian durante el día.
- **Lo más escuchado**: tus canciones y artistas más escuchados (últimos 30 días y siempre).
- **Recomendaciones dentro de la biblioteca**: «Porque escuchas X» (artistas tuyos parecidos que no has escuchado) y
  «Redescubre» (álbumes que no suenan hace tiempo o que nunca has puesto).
- **Radio** desde cualquier canción: cola de canciones parecidas de la biblioteca.
- **Descubre fuera de tu biblioteca**: artistas que no tienes, parecidos a los que más escuchas, con su página (foto, sus
  canciones más conocidas), fragmento de 30 s y botón «La quiero».
- **Lista de deseos** por usuario, en «Tu biblioteca».

## Fuera de alcance

- Descargar nada (fase 4). La lista de deseos guarda lo necesario para que la fase 4 busque en YouTube.
- Analizar el audio, filtrado colaborativo entre usuarios, editar el mix a mano.

## Lo que sería un fracaso aunque funcione

- Que el inicio tarde o se rompa porque Deezer no responde: lo de fuera va en su propia petición y, si falla, ese estante no sale.
- Que «Descubre» proponga artistas que ya tienes.
- Que salga de casa el historial de escucha: a Deezer solo van nombres de artistas de la biblioteca y ids de Deezer.
- Que el navegador hable con Deezer: fotos y fragmentos pasan por el servidor.
- Que el mix sea siempre lo mismo o lo mismo cada vez que recargas.
- Que escuchar un fragmento cuente como escucha, cambie la cola o se guarde en «seguir por donde iba».

## Restricciones

- Nunca se tocan los archivos de música. Las etiquetas no se cambian (agrupar géneros es solo para calcular).
- Deezer: API pública sin clave (`api.deezer.com`), límite de unas 50 peticiones cada 5 s. Los enlaces de los fragmentos
  caducan: no se guardan, se piden al servirlos.
- Hay pocas escuchas (41 al empezar la fase): todo tiene que funcionar con poco o ningún historial.
- Identidad de OmniPlayer (morado), nada de la marca de Spotify ni de Deezer más allá de citar la fuente.
- Despliegue solo con permiso de Nimex.

## Enfoques

1. **Reglas sencillas con escuchas, géneros y artistas parecidos de Deezer (elegido).** Funciona con poco historial,
   se explica fácil («porque escuchas X») y Deezer aporta lo que las etiquetas no saben (quién se parece a quién).
2. Analizar el audio (huellas o embeddings): mucho cálculo sobre un disco duro compartido con Jellyfin para una biblioteca
   de 820 canciones; no aporta nada para lo de fuera.
3. Filtrado colaborativo entre usuarios: con 2 usuarios y 41 escuchas no hay datos.
4. Last.fm en vez de Deezer: datos parecidos, pero exige que Nimex cree cuenta y clave; Deezer no, y da fragmentos de 30 s.

## Diseño

### Peso de una escucha

Cuenta una escucha con `completed = 1` o `ms_played >= 30 000`. Peso = `0,5 ^ (días desde la escucha / 30)`:
lo de hace un mes vale la mitad. «Lo más escuchado (siempre)» usa el número de escuchas sin peso.

### Familias de género

`genreFamilies(genre)`: minúsculas, se parte por `, / ; &` y cada trozo se lleva a una familia con una tabla
(`rap`, `hip hop`, `hip-hop`, `trap` → Hip-hop; `rock`, `alternative`, `metal`, `punk` → Rock; `house`, `dance`,
`club`, `electronic`, `edm`, `techno` → Electrónica; `pop` → Pop; `rnb`, `r&b`, `soul` → R&B; el resto se queda como está).
Una canción puede tener varias familias. Sin género: sin familia.

### Artistas parecidos

- Deezer: se busca cada artista de la biblioteca por nombre (`/search/artist`), se acepta si el nombre normalizado
  (minúsculas, sin acentos ni signos) coincide; se guarda el id en `deezer_artists(name_key, deezer_id, checked_at)`
  (también los no encontrados, para no repetir). Parecidos: `/artist/{id}/related`.
- Al arrancar y tras cada escaneo, en segundo plano, se buscan los ids que falten y sus parecidos, para que la primera
  visita al inicio no espere a Deezer (63 artistas ≈ 10 s en serie). Si alguien pide antes de que acabe, se le da lo que haya.
- Un artista «es tuyo» si su nombre normalizado coincide con uno de la biblioteca.
- Sin Deezer (caído o sin coincidencia): parecidos = artistas de la biblioteca que comparten familia de género.

### Caché de Deezer

Tabla `deezer_cache(key, body, fetched_at)`, 7 días. Peticiones en serie con 120 ms entre ellas, 5 s de límite cada una.
Un fallo no se guarda. Las fotos se guardan en disco en la carpeta de caché.

### Tu mix del día

`GET /me/mix` → `{ tracks, generatedFor: 'YYYY-MM-DD' }`, 50 canciones (menos si la biblioteca no da):
- ~40 % de tus canciones con más peso (sorteo ponderado);
- ~60 % de canciones de tus artistas parecidos y de tus familias de género que no has escuchado en 14 días;
- sin historial: se parte de tus me gusta; sin me gusta, de lo añadido hace poco.
- Sin el mismo artista dos veces seguidas. El sorteo usa una semilla `usuario + fecha` (zona Europe/Madrid): el mismo
  día da el mismo mix.
Se ve como tarjeta «Tu mix del día» en el inicio y como página (como una lista, sin editar), con «Guardar como lista».

### Lo más escuchado

`GET /me/top/tracks?range=30d|all&limit=` y `GET /me/top/artists?range=30d|all&limit=`. Estante en el inicio y página
`/mas-escuchado` con las dos pestañas.

### Recomendaciones de tu biblioteca

`GET /me/recommendations` → `{ becauseYouListen: [{ artist, artists[] }], rediscover: Album[] }`:
- hasta 3 estantes «Porque escuchas X» (X = tus 3 artistas con más peso), con artistas parecidos de la biblioteca que no
  has escuchado en 30 días;
- «Redescubre»: álbumes que escuchaste pero no en 90 días, y si faltan, álbumes que nunca has puesto (sorteo diario).

### Radio

`GET /tracks/:id/radio` → 50 canciones: la de partida primero, luego mezcla de su artista (máx. 5), de artistas parecidos
de la biblioteca y de su familia de género con año cercano (±5). En el menú «⋯»: «Iniciar radio».

### Descubre fuera de tu biblioteca

- `GET /me/discover` → `{ artists: [{ deezerId, name, because: string[] }] }`: parecidos de Deezer de tus 5 artistas con
  más peso (sin historial: de tus artistas con más canciones) que no son tuyos, ordenados por cuántos de tus artistas
  apuntan a ellos; hasta 12. Si Deezer falla: lista vacía (el estante no sale).
- `GET /discover/artists/:deezerId` → nombre, nº de fans y sus 10 canciones más conocidas (`deezerId, title, album,
  durationMs, inWishlist`).
- `GET /discover/artists/:deezerId/picture` y `GET /discover/tracks/:deezerId/cover`: fotos a través del servidor.
- `GET /discover/tracks/:deezerId/preview`: pide el enlace fresco a Deezer y pasa el MP3 (solo hosts de Deezer).
- Página `/descubre/:deezerId` con la cabecera de artista, botón para escuchar fragmentos y «La quiero» en cada canción.
- El fragmento suena en un reproductor aparte: pausa el principal, no cuenta como escucha y no toca la cola.

### Lista de deseos

Tabla `wishlist(user_id, deezer_track_id, title, artist, album, duration_ms, added_at, status 'pending'|'downloaded'|'failed',
PK(user_id, deezer_track_id))`. `GET /me/wishlist`, `PUT/DELETE /me/wishlist/:deezerTrackId` (el PUT consulta Deezer para
guardar título, artista y álbum). En «Tu biblioteca», fija bajo «Tus me gusta», con su página.
Cada usuario ve solo la suya; en la fase 4 el administrador verá las de todos para descargar.

### Inicio

Orden: saludo y accesos rápidos; Tu mix del día; Porque escuchas X (×3); Tus más escuchadas; Descubre fuera de tu
biblioteca; Redescubre; Añadidos hace poco; Tus artistas; Álbumes. Lo que esté vacío no sale.

## Lo que decide quien lo construya

Tamaños exactos de los estantes, textos menores, cómo se ve el botón de fragmento, y el ajuste fino de porcentajes si
con los datos reales el mix sale pobre.
