# Fase 8, bloque 2: Inicio, Mix, Más escuchado, Descubre y búsqueda fuera de la biblioteca (Android)

## Por qué

La app de Android se queda corta frente a la web móvil. El bloque 1 igualó las listas y el menú de canción. Este bloque
iguala lo que OmniPlayer te propone: el Inicio, el mix del día, lo más escuchado y la música de fuera de tu biblioteca
(Deezer), en el Inicio y en el buscador. La referencia es lo que ya hace la web; donde la app tiene algo que la web no
tiene y sirve sin conexión, se queda.

## Objetivos

- **Inicio**, en este orden:
  1. Saludo (como ahora).
  2. **Accesos rápidos:** hasta 8 álbumes, primero lo último escuchado (`GET /me/recent`) y luego lo último añadido
     (`GET /albums?sort=recent&limit=12`), sin repetir. Rejilla de 2 columnas. Cada pastilla: portada pequeña y título
     (2 líneas como mucho); al tocarla abre el álbum. Sustituye a la fila «Escuchado hace poco», que enseñaba lo mismo.
  3. **Hecho para ti:** dos tarjetas, «Tu mix del día» (portada en mosaico de sus canciones, subtítulo con los
     artistas principales) y «Tus más escuchadas» (subtítulo «Lo que más has escuchado este mes»). Cada una sale solo
     si tiene canciones. Tocar la tarjeta abre su página; su ▶ la pone a sonar desde el principio.
  4. **Porque escuchas X** (como ahora).
  5. **Descubre fuera de tu biblioteca:** artistas de `GET /me/discover` con su foto redonda; tocarlo abre su página.
     Si Deezer falla o no hay ninguno, la fila no sale y no se avisa de nada.
  6. **Redescubre** (como ahora).
  7. **Añadidos hace poco:** los 12 últimos álbumes añadidos.
  8. **Tus artistas** y **Álbumes:** 12 de cada, de la lista completa (`GET /artists`, `GET /albums?limit=500`), con
     la misma rotación diaria que la web: el elemento `i` es `lista[(día * 7 + i) % tamaño]`, con
     `día = floor(ahora_ms / 86 400 000)`.
  9. **Descargado** (como ahora).
  Sin conexión, el Inicio sigue como ahora: solo lo descargado.
- **Tu mix del día:** pantalla propia, con la misma pantalla de colección que álbumes, listas y «Me gusta» (cabecera,
  Reproducir, Aleatorio, menú de cada canción, descargar para escuchar sin conexión). Texto: «Lo que más escuchas y cosas
  parecidas de tu biblioteca. Cambia cada día.». En el menú de la cabecera, «Guardar como lista» crea una lista propia
  llamada `Mix del <día> de <mes>` (p. ej. «Mix del 25 de diciembre», a partir de `generatedFor`) con todas sus
  canciones y la abre. Sin canciones: «Todavía no hay música para hacer un mix.».
- **Lo más escuchado:** pantalla propia, con dos pastillas «Últimos 30 días» (por defecto) y «Siempre»:
  - fila «Tus artistas más escuchados», con «1 escucha» / «N escuchas» debajo de cada uno;
  - «Canciones», con la lista de canciones (las filas normales, con su menú).
  - Si no hay nada: «Este mes todavía no has escuchado nada entero.» (o «Todavía no has escuchado nada entero.» con
    «Siempre»), seguido de «Cuenta lo que escuchas al menos 30 segundos.».
  - Se pide de nuevo cada vez que se abre o se cambia de pastilla. Sin conexión: el aviso de sin conexión.
- **Artista de fuera** (`GET /discover/artists/:id`): foto redonda, «No está en tu biblioteca», nombre, «N fans en
  Deezer» (con separador de miles en español), una línea que explica el ▶ («Dale al play y la canción se descarga a tu
  biblioteca y empieza a sonar.» para administradores, «Escucha 30 segundos de cada canción.» para el resto), la lista
  de sus canciones y al final «Datos y fragmentos de Deezer.». Sin canciones: «Deezer no tiene canciones de este
  artista.».
- **Canción de fuera** (fila, en la página del artista y en el buscador): botón ▶ redondo, portada
  (`/discover/tracks/:id/cover`), título y una línea (el álbum; en el buscador «artista • álbum»), duración, y la
  etiqueta «En tu biblioteca» si ya la tienes. El ▶ hace lo mismo que en la web:
  - si ya la tienes (`trackId`), suena la tuya;
  - si eres administrador, se descarga (ver abajo);
  - si no, suena o se pausa el fragmento de 30 s.
  Mientras se descarga, el botón muestra que está ocupado y la línea dice en qué paso va (los mismos textos que la web).
- **Fragmentos de 30 s:** un reproductor aparte del principal (`/discover/tracks/:id/preview`, con el Bearer). Al
  ponerlo se pausa lo que suena; si el reproductor principal vuelve a sonar, el fragmento se para. No entra en la cola, no
  cuenta como escucha, no sale en la notificación ni en «seguir por donde iba». Se para al salir de la pantalla del
  artista de fuera o del buscador. Si falla: «No se ha podido poner el fragmento.».
- **Descargas de fuera** (solo administradores): `POST /downloads {deezerTrackId}` y luego `GET /downloads/:id` cada
  700 ms hasta `done` o `failed`. Las lleva una pieza de toda la app (como `Playlists`), así que siguen aunque cambies de
  pantalla. Al terminar:
  - si sigue siendo la última pedida y no has puesto otra cosa desde que la pediste, suena (`GET /tracks/:id`);
  - si no, aviso «“Título” ya está en tu biblioteca»;
  - si falla: «No se ha podido descargar “Título”. <error del servidor>».
  Tocar una que ya se está descargando no hace nada. Al terminar, lo que esté en pantalla y dependa de la biblioteca se
  vuelve a pedir (Inicio y buscador).
- **Buscador:** pastillas «Todo», «Tu biblioteca» y «Fuera de tu biblioteca», que se recuerdan en el móvil.
  - «Todo»: lo de ahora y, al final, hasta 10 canciones de fuera (`GET /discover/search?q=`); si Deezer falla o no hay
    nada, esa parte no sale.
  - «Tu biblioteca»: lo de ahora.
  - «Fuera de tu biblioteca»: solo canciones de fuera, de 25 en 25 con «Mostrar más»; «Buscando fuera de tu
    biblioteca…» mientras busca, «No hay nada con «q» fuera de tu biblioteca.» si no hay, y «Ahora no se puede buscar
    fuera de tu biblioteca. Prueba en un rato.» si falla.
  - La búsqueda de fuera necesita al menos 2 letras. Sin conexión, las pastillas no salen y se busca en lo descargado,
    como ahora.

## No objetivos

- «Reproduciendo desde…», ir al artista desde el reproductor y los videoclips: son el bloque 3. Por eso tampoco se
  espera al videoclip tras una descarga, como hace la web.
- Ningún cambio en el servidor: todo lo que hace falta ya existe.
- El panel de administración (lista de descargas, sustituir, subir) sigue solo en la web.

## Anti-objetivos

- Que un fragmento toque la cola, la notificación, las escuchas o «seguir por donde iba».
- Que una descarga te quite lo que estás escuchando si has puesto otra cosa mientras se bajaba.
- Que un fallo de Deezer rompa el Inicio o el buscador: lo de fuera desaparece en silencio, salvo en «Fuera de tu
  biblioteca», donde se dice.

## Restricciones

- Kotlin y Compose como el resto de la app; sin Hilt (dependencias por `UiDeps`/`AppGraph`).
- Las imágenes de fuera y los fragmentos van con el Bearer, como las portadas.
- Textos en español, iguales a los de la web donde la web ya los tiene.

## Enfoques

- **A. Piezas propias para lo de fuera y reutilizar lo demás (elegido).** El mix usa la pantalla de colección; Más
  escuchado es una pantalla pequeña nueva; los fragmentos tienen su propio reproductor ligero; las descargas las sigue una
  pieza de toda la app. Es el único que se porta como la web en los dos puntos delicados.
- **B. Fragmentos por el reproductor principal.** Menos código, pero el fragmento entraría en la cola, la notificación y
  las escuchas. Descartado.
- **C. Descargas atadas a su pantalla.** Más sencillo, pero al salir de la pantalla se pierde la descarga en curso.
  Descartado.

## Decidido por Nimex

- El ▶ de una canción de fuera funciona igual que en la web (administrador descarga, el resto oye el fragmento).
- Enfoque A.

## Decisiones mías (revisables)

- Los accesos rápidos sustituyen a la fila «Escuchado hace poco», porque enseñan lo mismo y más.
- «Descargado» queda al final del Inicio, porque es lo que funciona sin conexión.
- El estado de la descarga en curso se ve solo en la fila de la canción; el resultado llega como aviso o suena.
- El nombre «Mix del <día> de <mes>» sale de la fecha `generatedFor` (AAAA-MM-DD) tal cual, sin zona horaria, como en la
  web. Por eso `mix()` de la API de Android pasa a devolver también `generatedFor`.
- «No has puesto otra cosa» significa que la canción actual del reproductor principal no ha cambiado desde que pediste la
  descarga, por la vía que sea (cola, notificación, otra pantalla). Los fragmentos de 30 s no cuentan.
- Si hay menos de 8 álbumes distintos, los accesos rápidos enseñan los que haya; si no hay ninguno, no salen.

## Lo que queda al constructor

- Cómo se dibuja cada pieza, siempre con los componentes y colores que ya tiene la app.
- Cómo se reparte el código entre pantallas, modelos de vista y piezas compartidas.
- Los tests: cada comportamiento de arriba con su prueba, como en el bloque 1.
