# syntax=docker/dockerfile:1

# ── Compilación de la web ────────────────────────────────────────────────────
FROM node:24-alpine AS build
WORKDIR /app
RUN npm install -g pnpm@12.14.0
COPY package.json pnpm-lock.yaml ./
RUN pnpm install --frozen-lockfile
COPY . .
RUN pnpm build

# ── API (Node ejecuta el TypeScript directamente) + ffmpeg ───────────────────
FROM node:24-alpine AS api
WORKDIR /app
# python3 para yt-dlp (descargas de YouTube, fase 4). La versión de la imagen solo es el punto de partida: al arrancar
# se copia a /data/bin y se actualiza solo (ver server/downloads/install.ts).
RUN apk add --no-cache ffmpeg python3 && npm install -g pnpm@12.14.0
ADD https://github.com/yt-dlp/yt-dlp/releases/latest/download/yt-dlp /usr/local/bin/yt-dlp
RUN chmod 755 /usr/local/bin/yt-dlp
COPY package.json pnpm-lock.yaml ./
RUN pnpm install --prod --frozen-lockfile --ignore-scripts && npm uninstall -g pnpm
COPY server ./server
COPY src/api ./src/api
RUN mkdir -p /data /music && chown node:node /data
# uid/gid 1000: los archivos subidos quedan a nombre del usuario del servidor y Jellyfin los sigue leyendo.
USER node
ENV NODE_ENV=production PORT=3000 DATA_DIR=/data MUSIC_DIR=/music
EXPOSE 3000
HEALTHCHECK --interval=30s --timeout=3s CMD wget -qO- http://127.0.0.1:3000/api/v1/health || exit 1
CMD ["node", "server/index.ts"]

# ── Web (estáticos + proxy a la API) ─────────────────────────────────────────
FROM nginx:1.29-alpine AS web
COPY docker/nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build /app/dist /usr/share/nginx/html
EXPOSE 80
HEALTHCHECK --interval=30s --timeout=3s CMD wget -qO- http://127.0.0.1/healthz || exit 1
