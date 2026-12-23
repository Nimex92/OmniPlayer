# OmniPlayer — Diseño de la fase 1 (web)

Fecha: 2026-12-23 · Estado: aprobado por Nimex el 2026-12-23

## Para qué y por qué

Un reproductor de música propio, sin anuncios, que reproduce la biblioteca guardada en el servidor de casa
(`nimex@192.168.1.205`). Lo usan Nimex y su familia, cada uno con su cuenta. Nimex lo quiere **construir él**:
el proyecto en sí es la motivación, así que no se usa Jellyfin, Navidrome ni la API Subsonic como base, aunque
existan. Sí se usan piezas básicas (ffmpeg, una librería de etiquetas, SQLite).

Primero va la web. Después llegará una app en Kotlin para Android, compatible con Android Auto. La fase 1 tiene
que dejar el servidor y su API listos para que ese cliente se añada **sin rehacer nada**.

## Hoja de ruta (acordada)

1. **Fase 1 (este documento):** biblioteca, cuentas por invitación, explorar y reproducir con el móvil bloqueado,
   conversión a formato ligero, acceso desde fuera de casa, panel de administración con subida de música.
2. Favoritos, listas propias y «seguir por donde iba», sincronizados entre dispositivos.
3. Historial, mix de lo más escuchado y recomendaciones (solo de la biblioteca propia).
4. Identificador de canciones (huella acústica AcoustID/MusicBrainz → si falla, IA sobre el nombre de archivo →
   el administrador confirma), edición de etiquetas a mano, lista «Me falta» y módulo opcional de descarga desde
   YouTube (yt-dlp; solo administradores; a `music/_descargas`; uso familiar, decisión de Nimex).
5. App Android (Kotlin) y Android Auto.

## Lo que hay hoy (comprobado el 2026-12-23)

- Música en `/srv/media/media/music` (disco Media5TB, 2,1 TB libres): ~820 pistas, 19 GB: 632 FLAC, 177 MP3,
  11 M4A. Una carpeta por artista, **sin subcarpetas de álbum**, nombres de archivo sin patrón fijo
  (`04 David Guetta Feat. Kid Cudi , Memories.flac`, `14 Don't Be Afraid.mp3`). Las etiquetas están casi
  completas: solo 1 archivo sin título/artista/álbum. Hay algún `.jpg` de carátula y un `tvshow.nfo` suelto.
- Carpeta de música: propietario `nimex` (uid/gid 1000), permisos `2775`. Jellyfin también la lee.
- Servidor con 4 núcleos, Docker, Traefik (`*.home.arpa`, red `homelab`) y cloudflared (túnel a `*.example.com`).
- OmniReader (`~/Proyectos/OmniReader`) ya resuelve en este mismo servidor: cuentas con roles e invitaciones
  (`server/security.ts`, `server/app.ts`), subidas por trozos reanudables, despliegue con Docker + Traefik + túnel,
  datos en `/srv/media/...` y copias de SQLite con `VACUUM INTO`.

## Objetivos de la fase 1

- Escuchar la biblioteca desde el navegador del móvil, **dentro y fuera de casa**, y que **siga sonando con la
  pantalla bloqueada**, con controles y carátula en la pantalla de bloqueo.
- Cuentas por invitación; no hay registro abierto.
- Panel de administración: usuarios, estado de la biblioteca, subir música.
- API documentada con un contrato OpenAPI pensado para que la app Android sea un cliente más.
- Desde el primer día se guarda cada reproducción (usuario, pista, fecha, tiempo escuchado), para las fases 2 y 3.

## No objetivos (fase 1)

Favoritos, listas, reanudar, recomendaciones, identificador, edición de etiquetas, YouTube, modo sin conexión,
app Android. La web puede instalarse como PWA (manifest), pero no funciona sin red.

## Antiobjetivos (sería un fracaso aunque funcione)

- Que la música se corte al bloquear el móvil o al cambiar de app.
- Que el servidor **modifique, mueva o renombre** los archivos que ya existen en `music/`. Las únicas escrituras en
  esa carpeta son las subidas nuevas.
- Que alguien sin invitación pueda entrar, o que se pueda descargar o reproducir audio sin sesión.
- Que una decisión de la fase 1 obligue a cambiar la API o la base de datos de forma incompatible al llegar Android.
- Gastar 40 MB de datos móviles por canción sin que el usuario lo haya pedido.

## Enfoques considerados

| | Enfoque | A favor | En contra |
|---|---|---|---|
| **A ✔** | TypeScript: servidor Hono + `node:sqlite`, web React + Vite + Tailwind, como OmniReader | Reutiliza cuentas, subidas por trozos y despliegue ya probados; un lenguaje; la primera canción suena antes | Sin código compartido con Kotlin (el contrato OpenAPI hace de puente) |
| B | Servidor Kotlin (Ktor) + web React | Mismo lenguaje que la app; modelos compartidos | Rehacer lo ya resuelto; JVM y Gradle más pesados; lo compartido es poco |
| C | Servidor Rust o Go | Un binario ligero | Rendimiento innecesario para una casa; más curva y más tiempo hasta la primera canción |

**Nimex eligió A.** Se descartaron construir sobre Jellyfin/Navidrome o implementar la API Subsonic, porque quiere
algo suyo.

## Decisiones tomadas

- **Nombre y carpeta:** `~/Proyectos/OmniPlayer`, repo git propio, rama `main`. El nombre es provisional, elegido
  por Claude por la familia de OmniReader; Nimex puede cambiarlo.
- **Stack:** opción A. Mismas convenciones que OmniReader: TS strict, pnpm, Vite, Tailwind 4, React 19, oxlint,
  Vitest y Playwright, servidor en TS sin compilar (`node` ejecuta TS directamente) y UI en español.
- **API propia REST + contrato `api/openapi.yaml`**, escrito y mantenido a mano junto al código. La web lo cumple y
  la app Android generará su cliente a partir de él. Todo bajo `/api/v1/`.
- **Autenticación:** cuentas con correo y contraseña (scrypt, como OmniReader), roles `admin` y `user`, alta solo
  por enlace de invitación que crea un administrador, y el primer administrador sale de `ADMIN_EMAIL`. La sesión es
  un token aleatorio del que solo se guarda el hash. La web lo usa en una cookie `HttpOnly`, `Secure` y
  `SameSite=Lax`; los clientes nativos lo envían como `Authorization: Bearer`. El servidor acepta las dos formas
  desde la fase 1. Hay límite de intentos de inicio de sesión. El acceso con Google no entra en la fase 1.
- **Acceso:** `https://musica.home.arpa` por Traefik en casa y `https://musica.example.com` por el túnel de
  Cloudflare fuera. El nombre público en Cloudflare lo añade Nimex en su panel. **No se usa Cloudflare Access**:
  el login es el de la app. Nimex no sabe si lo tiene activo en `*.example.com`, así que el despliegue comprueba que
  una petición con `Authorization: Bearer` y una de audio con `Range` llegan desde fuera sin pasar por otra pantalla
  de login. Si Access aparece, se deja fuera de él el nombre `musica.example.com`.
- **Biblioteca:** el escáner recorre `music/` y lee las etiquetas: título, artista, artista del álbum, álbum,
  número de pista y de disco, año, género, duración, carátula incrustada y formato/bitrate. Agrupa por etiquetas,
  no por carpetas. Un álbum es (artista del álbum, o artista si no hay; álbum). Las pistas sin álbum van a un
  «Sin álbum» de su artista. Si no hay etiquetas, el título es el nombre del archivo y el artista la carpeta
  padre. Además se marcan como «con problemas» para el panel.
- **Carátulas:** primero la incrustada, luego `cover/folder.jpg|png` de la carpeta, y si no hay ninguna, un
  marcador. Se guardan miniaturas en caché.
- **Identidad de pista estable** *(decisión de Claude tras la revisión)*: un hash **solo del audio**, sin las
  etiquetas. Se calcula con `ffmpeg -i <f> -map 0:a -c copy -f md5 -`, que copia sin decodificar y es rápido.
  Así se mantiene si un archivo se mueve o se le cambian las etiquetas con otro programa (Picard…). No se usa un
  hash de tamaño + bloques porque las etiquetas FLAC/ID3 viven en esos bloques y cambiarían el ID. La ruta se
  guarda aparte y se actualiza al escanear. Si dos archivos tienen el mismo audio, son una sola pista con varios
  archivos: se reproduce el primero que exista y el panel los muestra como duplicados.
- **Correcciones de etiquetas** *(decisión de Claude, para la fase 4)*: se guardarán en la base de datos como
  capa encima de lo leído del archivo, nunca escribiendo en los archivos existentes. La fase 1 ya separa en el
  esquema «lo leído del archivo» de «lo mostrado», para no tener que migrar después.
- **Escaneo:** al arrancar, con el botón «volver a escanear» del panel, después de cada subida y de forma periódica
  (por ejemplo cada hora). Es incremental: solo se releen los archivos cuyo tamaño o fecha de modificación ha
  cambiado. Las pistas que desaparecen se marcan como no disponibles y no se borran, para no perder su historial.
- **Streaming:**
  - *Original:* el archivo tal cual, con soporte de `Range`, para poder saltar a cualquier punto.
  - *Ahorro de datos:* el servidor convierte con ffmpeg a **AAC ~160 kbps en M4A** (con `faststart`), guarda el
    resultado en una caché en disco con límite de tamaño y lo sirve con `Range`. La primera vez espera a que esté
    entero, unos segundos; así saltar dentro de la canción funciona. Se usa un **solo formato ligero para todos**
    porque en casa hay **Android e iPhone**: AAC suena en Safari/iOS, en Chrome y en el reproductor de Android
    (Media3/ExoPlayer). Opus se descartó por su soporte irregular en iOS.
  - Los MP3/M4A de bitrate ≤ 192 kbps se sirven siempre tal cual. El FLAC original suena en todos los navegadores
    actuales, Safari incluido.
  - *Calidad:* es un ajuste por dispositivo con tres valores: Original, Ahorro de datos y Automática (por defecto).
    **Automática la decide el servidor**, no el navegador, porque Safari no dice si hay wifi o datos. Si la
    petición viene de la red de casa (IP de la LAN, o la IP pública de casa cuando entra por el túnel), sirve el
    original; si no, la versión ligera. La respuesta indica qué versión se ha servido.
- **Dispositivos:** Android (Chrome) **e iPhone (Safari, y la web añadida a la pantalla de inicio)**. Los dos
  tienen que cumplir los criterios de «listo».
- **Reproducción en la web:** cola de reproducción (álbum, artista entero, aleatorio, siguiente/anterior, repetir).
  Las letras no entran. Funciona en segundo plano con un elemento `<audio>` y la Media Session API (título,
  artista, carátula, play/pausa/siguiente/anterior/buscar en la pantalla de bloqueo). Hay minirreproductor fijo y
  vista de reproductor completa.
- **Registro de escuchas:** hay un evento al empezar y otro al terminar o saltar la canción, con el tiempo
  escuchado. Va en un endpoint propio de la API, para que Android lo use igual.
- **Explorar:** listas de artistas, álbumes y canciones, ficha de artista y de álbum, y búsqueda por título,
  artista o álbum.
- **Panel de administración:**
  - *Usuarios:* invitar, cambiar rol, desactivar y borrar. No se puede quitar al último administrador.
  - *Biblioteca:* contadores, espacio ocupado, volver a escanear y lista de archivos con problemas.
  - *Subir:* arrastrar archivos o carpetas. La subida va por trozos de menos de 100 MB (límite del túnel de
    Cloudflare) y se puede reanudar. Lo subido se coloca en `music/Artista/Álbum/` según sus etiquetas, o en
    `music/_sin_identificar/` si no tiene. Nunca se sobrescribe un archivo existente: si el nombre coincide, se
    añade un sufijo, y si el contenido es idéntico, se descarta y se avisa.
- **Despliegue:** `compose.yaml` como el de OmniReader, con contenedor web (nginx) y contenedor api (Node + ffmpeg),
  red `homelab` y etiquetas de Traefik.
  - Rutas en el servidor: `MUSIC_DIR=/srv/media/media/music` se monta con escritura en `/music`, y
    `DATA_DIR=/srv/media/omniplayer` en `/data` (indicado por Nimex; antes «musicfy»). Dentro, un árbol fijo:
    `db/` (SQLite y su WAL), `cache/transcodes/` (versiones AAC), `cache/covers/` (miniaturas),
    `uploads/` (trozos de subida a medias) y `backups/` (copias `VACUUM INTO`). Nada pesado va al disco raíz.
  - El contenedor api corre como uid/gid 1000, para que los archivos subidos sean de `nimex` y Jellyfin los siga
    leyendo.
  - Los nombres de contenedor llevan el prefijo `omniplayer-`, porque la red `homelab` es compartida.
  - El README documenta la copia de seguridad de SQLite con `VACUUM INTO`.

## Qué significa «listo» en la fase 1

En el móvil de Nimex, con datos móviles y fuera de la wifi de casa:
1. Entra en `https://musica.example.com`, inicia sesión y ve su biblioteca con carátulas.
2. Pone un álbum, bloquea el móvil y la música sigue sonando. Desde la pantalla de bloqueo pasa de canción y ve
   título y carátula.
3. Con «Automática», lo que suena es la versión ligera.
4. Desde el panel invita a un familiar, que crea su cuenta con el enlace y puede escuchar, pero no ve el panel.
5. Sube un álbum desde el ordenador y aparece en la biblioteca sin tocar nada más.

Reparto *(decisión de Claude)*: Claude despliega en `192.168.1.205` (pidiendo permiso a Nimex antes de cada
despliegue) y comprueba los puntos 1, 3, 4 y 5 desde un navegador, incluido el acceso por `musica.example.com`. El
punto 2 (móvil bloqueado y pantalla de bloqueo) lo prueba Nimex en un Android y en un iPhone reales, porque
Claude no puede. Si iOS falla en segundo plano, se arregla dentro de la fase 1.

Además: tests unitarios del escáner, la agrupación, la autenticación y el streaming con `Range`; E2E de los flujos
anteriores con audio de prueba generado con ffmpeg (nunca la música real), y README con despliegue y copias.

## Lo que queda a criterio del constructor

Esquema exacto de la base de datos, rutas de la API (dentro de `/api/v1` y documentadas en OpenAPI), librería de
lectura de etiquetas, tamaño de las miniaturas y de la caché, paginación, diseño visual (oscuro por defecto,
cómodo en móvil y accesible), orden de construcción dentro de la fase (propuesto: sonar → cuentas → panel) y
estructura de carpetas del repo.
