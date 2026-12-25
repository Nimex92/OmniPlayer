# OmniPlayer

Reproductor de música propio para la biblioteca del servidor de casa, sin anuncios. Web primero; más adelante, app
Android (Kotlin) con Android Auto sobre la misma API.

- **Diseño:** [docs/superpowers/specs/2026-12-23-fase1-design.md](docs/superpowers/specs/2026-12-23-fase1-design.md)
- **Contrato de la API:** [api/openapi.yaml](api/openapi.yaml) (`/api/v1`; sesión por cookie `op_session` o `Authorization: Bearer`)

## Qué hace (fase 1)

- Lee la carpeta de música (FLAC, MP3, M4A, OGG, Opus, WAV) y la organiza por **etiquetas**, no por carpetas.
  Cada canción se identifica por su audio: moverla o retocar sus etiquetas no le cambia la identidad.
- Cuentas solo por invitación; roles administrador y familia.
- Reproduce en segundo plano con el móvil bloqueado, con controles y carátula en la pantalla de bloqueo.
- Calidad **Automática**: el archivo original en casa y AAC 160 kbps fuera (el servidor convierte y guarda la
  versión ligera; mientras suena una canción prepara la siguiente).
- Panel de administración: invitaciones y cuentas, estado de la biblioteca y archivos con problemas, y subida de
  música por trozos (se coloca en `Artista/Álbum/` según sus etiquetas; nunca sobrescribe ni toca lo existente).
- Guarda cada escucha (para «seguir por donde iba», historial y recomendaciones en fases siguientes).
- **Perfil** (fase 6): cada uno cambia su nombre y su foto; las listas se pueden hacer públicas, salen en el perfil
  de su dueño y los demás las escuchan y las guardan en su biblioteca. También se buscan personas y listas.
- **Dispositivos** (fase 7): suena un equipo por cuenta (las pestañas de un navegador cuentan como uno) y los demás
  hacen de mando, con selector para pasar la música de uno a otro y para cambiar el nombre del equipo.

## Desarrollo

Requisitos: Node 24+, pnpm 12, ffmpeg.

```bash
pnpm install
MUSIC_DIR=~/Música DATA_DIR=./data ADMIN_EMAIL=tu@correo ADMIN_PASSWORD=una-clave-larga pnpm dev:api   # API en :3000
pnpm dev                                                                                               # web en :5173
pnpm test:all   # tipos, lint, tests del servidor y de la web, y E2E (Playwright)
```

Las pruebas generan su propio audio con ffmpeg; nunca usan la música real.

## App de Android

App nativa (Kotlin, Jetpack Compose, Media3) sobre la misma API, con Android Auto, descargas y modo sin conexión.
El proyecto está en `android/`.

**Requisitos:** JDK 21 y Android SDK (plataforma 35 y build-tools). Con las rutas de tu entorno cargadas
(`source ~/Android/env.sh`, que define `JAVA_HOME` y `ANDROID_HOME`).

**Compilar:**

```bash
source ~/Android/env.sh
cd android
./gradlew assembleRelease
```

El APK queda en `android/app/build/outputs/apk/release/app-release.apk`. Se firma con la clave descrita más abajo;
si no existe `android/keystore.properties` la compilación funciona igual, pero el APK sale **sin firmar** y no se
puede instalar.

Para que la pantalla de acceso proponga tu servidor, añade a `android/local.properties` (ignorado por git) la línea
`omniplayer.server=https://musica.example.com` con tu dirección. Sin ella, el campo del servidor sale vacío.

**Antes de instalar la app, actualiza el servidor.** La app necesita la migración 6 de la base de datos (el
`clientPlayId` de las escuchas, para que una escucha reenviada sin red no se cuente dos veces). Primero haz una copia
de la base de datos (ver «Copia de seguridad de la base de datos» más abajo) y después actualiza el servidor
(`git pull && docker compose up -d --build`); la migración se aplica sola al arrancar. Con un servidor antiguo, una
escucha reenviada tras perder la red se cuenta dos veces.

**Instalar** (con la depuración USB activada en el móvil):

```bash
adb install -r android/app/build/outputs/apk/release/app-release.apk
```

Por wifi, con «Depuración inalámbrica» (Opciones de desarrollador): en el móvil, «Vincular dispositivo con código»
y luego:

```bash
adb pair IP-DEL-MOVIL:PUERTO-DE-VINCULACION    # pide el código de seis cifras
adb connect IP-DEL-MOVIL:PUERTO                # el puerto que muestra la pantalla principal de Depuración inalámbrica
adb install -r android/app/build/outputs/apk/release/app-release.apk
```

`-r` reinstala conservando los datos, siempre que el APK esté firmado con la misma clave.

**Primer inicio de sesión:** escribe la dirección del servidor con `https` (por ejemplo `https://tu-servidor`) y
entra con tu propia cuenta. Cada persona inicia sesión con la suya; la app guarda un token, no la contraseña.

**Android Auto:** para que el coche vea una app instalada fuera de Play Store hay que permitir las fuentes
desconocidas: Android Auto → Ajustes → tocar 10 veces «Versión» → menú ⋮ → «Ajustes de desarrollador» →
activar «Fuentes desconocidas».

**Sin conexión:** solo suena lo descargado (canciones, álbumes, listas y Tus me gusta marcados para descargar), y la
búsqueda busca dentro de eso. Las escuchas y los ♥ se guardan en el móvil y se envían al servidor cuando vuelve la
conexión. Lo que no está descargado necesita red. Por defecto solo se descarga con wifi; en «Descargas y ajustes» se
puede permitir también con datos.
**Cerrar sesión borra las descargas** de ese móvil.

**Clave de firma:** vive fuera del repositorio, en `~/Android/keystores/omniplayer.jks`, y su contraseña solo en
`android/keystore.properties` (ambos ignorados por git). Haz copia de las dos cosas en un lugar seguro: si se
pierde la clave, el APK nuevo no podrá actualizar al instalado y habrá que desinstalar y reinstalar, lo que
**borra las descargas**.

## Despliegue (servidor de casa)

1. `git clone` en el servidor y `cp .env.example .env`; rellena `ADMIN_EMAIL` y revisa las rutas:
   - `MUSIC_DIR=/srv/media/media/music` (se monta con escritura solo para las subidas)
   - `DATA_DIR=/srv/media/omniplayer` (en el disco grande, nunca en el disco raíz)
2. `mkdir -p /srv/media/omniplayer && docker compose up -d --build`
3. `docker compose logs api` muestra el enlace para crear la cuenta del primer administrador.
4. En Cloudflare (Zero Trust → Networks → Tunnels → el túnel de casa → Public hostname): tu nombre público (p. ej. `musica.example.com`) →
   `http://omniplayer:80`. Sin Cloudflare Access delante: el inicio de sesión es el de la app (la app de Android
   usa `Bearer` y no podría pasar otra pantalla de login).
5. En casa también responde en `https://musica.home.arpa` (Traefik).
6. Los dispositivos usan un WebSocket en `/api/v1/devices/socket`: nginx ya lo deja pasar y por Cloudflare
   (con tu nombre público) funciona: comprobado el 2026-12-24 con el móvil y Chrome conectados más de 2 minutos
   sin cortes. Por Traefik (`musica.home.arpa`) está sin comprobar: si cambia la cabecera `Host` el servidor rechaza
   la conexión del navegador, y su tiempo de espera podría cortarla cada minuto.

Árbol de `DATA_DIR`: `db/omniplayer.db` (SQLite, WAL), `cache/transcodes/` (versiones AAC, máx. 20 GB),
`cache/covers/` (miniaturas), `uploads/` (subidas a medias; se borran a los 7 días), `avatars/` (fotos de perfil; entran en la copia de
`DATA_DIR`), `backups/`.

### Copia de seguridad de la base de datos

La base usa WAL: no basta con copiar el archivo. Copia consistente:

```bash
docker exec omniplayer-api node -e "new (require('node:sqlite').DatabaseSync)('/data/db/omniplayer.db').exec(\"VACUUM INTO '/data/backups/omniplayer-$(date +%F).db'\")"
```

Las cachés se pueden borrar sin perder nada: se regeneran.
