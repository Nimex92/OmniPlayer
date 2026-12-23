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

## Desarrollo

Requisitos: Node 24+, pnpm 12, ffmpeg.

```bash
pnpm install
MUSIC_DIR=~/Música DATA_DIR=./data ADMIN_EMAIL=tu@correo ADMIN_PASSWORD=una-clave-larga pnpm dev:api   # API en :3000
pnpm dev                                                                                               # web en :5173
pnpm test:all   # tipos, lint, tests del servidor y de la web, y E2E (Playwright)
```

Las pruebas generan su propio audio con ffmpeg; nunca usan la música real.

## Despliegue (servidor de casa)

1. `git clone` en el servidor y `cp .env.example .env`; rellena `ADMIN_EMAIL` y revisa las rutas:
   - `MUSIC_DIR=/srv/media/media/music` (se monta con escritura solo para las subidas)
   - `DATA_DIR=/srv/media/omniplayer` (en el disco grande, nunca en el disco raíz)
2. `mkdir -p /srv/media/omniplayer && docker compose up -d --build`
3. `docker compose logs api` muestra el enlace para crear la cuenta del primer administrador.
4. En Cloudflare (Zero Trust → Networks → Tunnels → el túnel de casa → Public hostname): `musica.example.com` →
   `http://omniplayer:80`. Sin Cloudflare Access delante: el inicio de sesión es el de la app (la app de Android
   usa `Bearer` y no podría pasar otra pantalla de login).
5. En casa también responde en `https://musica.home.arpa` (Traefik).

Árbol de `DATA_DIR`: `db/omniplayer.db` (SQLite, WAL), `cache/transcodes/` (versiones AAC, máx. 20 GB),
`cache/covers/` (miniaturas), `uploads/` (subidas a medias; se borran a los 7 días), `backups/`.

### Copia de seguridad de la base de datos

La base usa WAL: no basta con copiar el archivo. Copia consistente:

```bash
docker exec omniplayer-api node -e "new (require('node:sqlite').DatabaseSync)('/data/db/omniplayer.db').exec(\"VACUUM INTO '/data/backups/omniplayer-$(date +%F).db'\")"
```

Las cachés se pueden borrar sin perder nada: se regeneran.
