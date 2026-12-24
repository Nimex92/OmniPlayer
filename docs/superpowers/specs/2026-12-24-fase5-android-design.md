# Fase 5: app de Android con Android Auto y escucha sin conexión

Fecha: 2026-12-24. Enfoque A (Kotlin nativa) elegido por Nimex: «La app de momento la vamos a construir en kotlin
nativo, iOS ya lo haremos más adelante, la opción A».

## Para qué

Nimex quiere OmniPlayer **en el coche** (Android Auto) y **escuchar sin conexión** en su día a día y cuando no hay
cobertura. La web ya suena con el móvil bloqueado, pero no llega al coche y sin red no suena. La app es un cliente más
del mismo servidor: las mismas cuentas, listas, me gusta, escuchas y «seguir por donde iba» que la web.

## Decisiones de Nimex

- **Para el coche y para escuchar sin conexión.** El espacio del móvil no le preocupa.
- **Normalmente suena desde el servidor; lo que marque como «Descargar» se guarda en el móvil** (como Spotify), no un
  móvil que se llena solo.
- **De momento la usa solo él**, pero **en la app cada cual inicia sesión con su cuenta**: nada de cuenta fija dentro
  de la app.
- **Kotlin nativa** (enfoque A), como se acordó en la fase 1. **iOS, más adelante**, en otra fase.

## Objetivos

1. **Iniciar sesión** con correo y contraseña de una cuenta de OmniPlayer (las cuentas se siguen creando por invitación
   en la web). La sesión dura lo que dura en el servidor (90 días, deslizante); «Cerrar sesión» la cierra.
2. **Explorar y escuchar** en el móvil: inicio (tu mix, lo último que has escuchado, recomendaciones de tu biblioteca),
   buscar en tu biblioteca, tu biblioteca (Tus me gusta, listas, artistas, álbumes), páginas de álbum, artista y lista,
   reproductor en grande y minirreproductor. Dar y quitar «me gusta».
3. **Música de fondo de verdad:** sigue con la pantalla bloqueada y con la app cerrada; controles en la notificación,
   la pantalla de bloqueo, los auriculares Bluetooth y el volante.
4. **Android Auto:** en la pantalla del coche, sin tocar el móvil, se puede explorar Tus me gusta, tus listas, tu mix,
   lo último escuchado, lo descargado, artistas y álbumes; buscar por voz («pon Linkin Park en OmniPlayer»); y ver lo que
   suena con sus controles.
5. **Descargar para escuchar sin conexión:** un botón «Descargar» en una lista, un álbum, Tus me gusta y en una canción
   suelta.
   - Una lista, un álbum o Tus me gusta descargados **se mantienen al día**: lo que se añade se descarga; lo que se quita
     se borra del móvil (salvo que otra cosa descargada lo siga pidiendo).
   - Se descarga **la versión original** (`quality=original`, FLAC incluido).
   - **Solo con wifi** por defecto; un ajuste permite usar datos.
   - Lo descargado **siempre suena desde el móvil**, haya red o no: no gasta datos ni se corta en un túnel.
   - Una pantalla de Descargas muestra lo descargado, lo que falta y cuánto ocupa, y permite quitarlo todo.
6. **Sin red:** la app y Android Auto enseñan solo lo descargado y lo dicen claramente. Las escuchas hechas sin red se
   guardan en el móvil y se mandan al servidor al volver la conexión, con su hora real (cuentan para el mix y las
   recomendaciones). Los «me gusta» dados sin red también se mandan después.
7. **Seguir por donde iba**, compartido con la web: al abrir la app se recupera la cola del servidor en pausa (como en la
   web); lo que suena en el móvil se guarda en el servidor igual que hace la web (gana el último que guarda).
8. **Identidad propia:** logo de Nimex, paleta morada de la web (tinta `#0b0811`, ciruela `#15101d`, texto `#f3eefb`,
   secundario `#a99cbd`, lila `#c4a5ff`, violeta `#8b5cf6` → orquídea `#d946ef`), en español.

## Fuera de alcance (esta fase)

- Videoclips en la app (la sincronía ya está separada en `src/api/videoSync.ts` para portarla después).
- Buscar y descargar música **de fuera** (YouTube/Deezer), administración, subir música, crear o editar listas: se
  siguen haciendo en la web.
- iPhone: será una fase propia más adelante (mientras, la familia con iPhone sigue en la web). Publicar en Google Play.
- Cola compartida en tiempo real entre dispositivos (solo «seguir por donde iba», como ya hace la web).

## Lo que sería un fracaso aunque funcione

- Que la música se corte al bloquear el móvil, cambiar de app, entrar en el coche o perder la cobertura con algo
  descargado.
- Que algo marcado como descargado tire de datos móviles o no suene sin red.
- Gastar datos móviles descargando sin que Nimex lo haya permitido.
- Que el móvil guarde la contraseña, o que la sesión de una cuenta se vea al iniciar con otra.
- Escuchas perdidas o duplicadas al volver la red.
- Cambiar la API o la base de datos del servidor de forma incompatible con la web.
- Que el móvil, al recuperar la red, pise lo que se ha escuchado después en la web.

## Enfoques considerados

| | Enfoque | A favor | En contra |
|---|---|---|---|
| **A ✔** | **Kotlin nativa:** Jetpack Compose + Media3 (`MediaLibraryService` + ExoPlayer) + Room + WorkManager | Android Auto, la pantalla de bloqueo y el modo sin conexión son la base y no un añadido; es lo oficial de Google | Pantallas nuevas, más trabajo |
| B | La web dentro de una app (WebView) más un reproductor nativo para Android Auto | Reutiliza las pantallas de la web | Dos reproductores que se pisan la cola; sin conexión dentro de una web es frágil |
| C | Kotlin Multiplatform para tener iPhone algún día | Un código para dos sistemas | Mucha complejidad para un iPhone que hoy nadie necesita; Auto sigue siendo nativo |

**Nimex eligió la A**; iOS se hará más adelante aparte, así que no se paga ahora la complejidad de la C.

## Cómo se construye

### Dónde y con qué

- Carpeta `android/` en el mismo repo (rama `fase-1-web`, como todo), con su propio Gradle wrapper.
- Herramientas ya instaladas en el PC (`~/Android/env.sh`): JDK 21, SDK con `android-35`, build-tools 34/35, emulador y
  la imagen `fluxify-test`. Se compila con `source ~/Android/env.sh`.
- Paquete `dev.nimex.omniplayer`, `minSdk 29`, `targetSdk 35`. Kotlin + Compose (Material 3 con tema propio, sin el
  morado por defecto de Material ni nada que recuerde a Spotify).
- Librerías: Media3 (exoplayer, session), Room, WorkManager, OkHttp, kotlinx.serialization, Coil para portadas,
  DataStore. Las versiones exactas las fija el constructor (las estables más recientes compatibles con lo instalado).

### Servidor

La API ya cubre casi todo:

- `POST /auth/login` devuelve `{ token, user }` y el servidor acepta `Authorization: Bearer <token>`.
- `GET /tracks/{id}/stream?quality=…` admite `Range`; `quality=original` para descargar y `auto` al escuchar desde el
  servidor (original en casa, ligera fuera).
- `POST /plays` acepta `startedAt` y `client` (`android` o `android-auto`); `PATCH /plays/{id}` con `msPlayed`.
- `GET/PUT /me/playback` para «seguir por donde iba».
- Me gusta, listas, álbumes, artistas, mix, recientes, recomendaciones y búsqueda, como los usa la web.

Un único cambio en el servidor, compatible con la web (decisión mía, tras la revisión del diseño):

- **`POST /plays` acepta un `clientPlayId` opcional** (un id que genera el móvil) y, opcionalmente, `msPlayed` y
  `completed` en la misma petición. Si llega otra vez el mismo `clientPlayId` de la misma cuenta, el servidor no crea
  otra escucha: devuelve la que ya tenía (y actualiza el tiempo si es mayor). Así una escucha mandada desde un túnel,
  cuya respuesta se pierde, se puede reintentar sin duplicarse. La web no lo usa y sigue igual.

El contrato es `api/openapi.yaml`. Si la app necesitara algo más, se añade al servidor sin romper la web y se apunta
en el contrato.

### Sesión

- Pantalla de inicio de sesión: servidor (por defecto `https://musica.example.com`), correo y contraseña. El servidor
  se puede cambiar, pero solo a una dirección `https` con un certificado válido: `musica.home.arpa` no lo tiene, y
  tampoco hace falta, porque desde casa `musica.example.com` ya sirve la calidad original (decisión mía).
- **Solo se guarda el token**, cifrado con una clave del Android Keystore; la contraseña nunca se guarda.
- Un 401 lleva a iniciar sesión de nuevo **sin borrar lo descargado** (la sesión caducó, no cambió la persona).
- **Cerrar sesión** borra el token, la cola local y **todo lo descargado** de esa cuenta: al entrar con otra cuenta no
  queda nada de la anterior.

### Reproducción

- Un `MediaLibraryService` de Media3 con ExoPlayer es el único reproductor: lo usan las pantallas de la app, la
  notificación, la pantalla de bloqueo, el Bluetooth y Android Auto.
- Cada canción se reproduce desde su archivo descargado si existe; si no, desde el servidor con el token en la cabecera.
- Audio focus (bajar el volumen con el navegador del coche, pausar con una llamada) y pausa al desconectar los
  auriculares.
- Escuchas: se abre al empezar una canción y se cierra con el tiempo escuchado al acabar, saltar o parar, igual que la
  web. Cada escucha lleva su `clientPlayId`; sin red, quedan en una cola local que se manda al volver la conexión
  (completas, en una sola petición) y se puede reintentar sin duplicar.
- «Seguir por donde iba»: se guarda en el servidor al cambiar de canción, al pausar y cada cierto tiempo mientras suena,
  como la web, y también en el móvil. Decisiones mías:
  - **Al abrir la app**, si no está sonando nada, se recupera la cola del servidor en pausa. Si ya está sonando (el
    servicio seguía vivo o se arrancó desde el coche), no se toca.
  - **Al darle al play desde el coche o los auriculares sin abrir la app**, sigue por donde iba: la cola guardada en
    el móvil, o la del servidor si es más reciente y hay red (como hace Spotify).
  - **Lo escuchado sin red** se sube al volver la conexión solo si en el servidor no ha cambiado nada desde la última
    vez que el móvil lo leyó (se compara su `updatedAt`). Si mientras tanto se escuchó algo en la web, gana la web y lo
    del móvil se queda solo en el móvil.

### Android Auto

- Árbol de navegación del `MediaLibraryService`: Inicio (mix y recientes), Tus me gusta, Listas, Descargado, Artistas,
  Álbumes. Cada nodo con su portada.
- Búsqueda por voz con `onSearch`, contra `/search` de tu biblioteca (o contra lo descargado si no hay red).
- Sin red, el árbol enseña solo lo descargado.
- Como la app no viene de Google Play, Nimex activa una vez en los ajustes de desarrollador de Android Auto la opción
  «Fuentes desconocidas». Se deja explicado en el README.

### Descargas

- Room guarda qué colecciones (lista, álbum, Tus me gusta) y canciones sueltas están marcadas, y qué archivos hay.
- Los archivos van en el almacenamiento propio de la app (no necesita permisos; se borran al desinstalarla).
- Un trabajo de WorkManager descarga lo que falta, con la condición de red elegida (wifi por defecto), reanuda si se
  corta y vuelve a intentarlo si falla.
- Las colecciones marcadas se comparan con el servidor al abrir la app y cada pocas horas con wifi, para bajar lo nuevo
  y borrar lo que ya no está.
- Una canción que pide más de una colección se guarda una sola vez y solo se borra cuando ninguna la pide.

### Pruebas

- Unitarias (JUnit) con un servidor HTTP falso (MockWebServer): sesión, descargas, sincronía de colecciones, escuchas
  sin red, «seguir por donde iba».
- Servidor: pruebas del `clientPlayId` (mismo id dos veces = una escucha; otra cuenta con el mismo id no choca; sin id,
  igual que ahora), en `tests/server/` como el resto.
- Room con su base de datos en memoria.
- Unas pocas pruebas en el emulador de las pantallas principales y de que suena.
- Android Auto se prueba con el simulador oficial (Desktop Head Unit) en el PC, con capturas.
- Las pruebas no salen a internet ni tocan el servidor de casa.
- Al final, Nimex la prueba en su móvil y en el coche.

### Instalación

- APK firmado con una clave propia guardada en el PC, **fuera del repo**.
- Se instala en el móvil de Nimex por USB o por wifi (`adb`), con su permiso y con el móvil en modo desarrollador.
- Desplegar la app no toca el servidor.

## Lo que queda a criterio del constructor

- Versiones exactas de AGP, Kotlin, Compose y las librerías.
- Organización interna de paquetes y pantallas, siempre que la reproducción viva en un solo servicio.
- Cada cuánto se guarda «seguir por donde iba» mientras suena y cada cuánto se revisan las colecciones.
- Diseño detallado de cada pantalla, a partir de la web y su paleta.
