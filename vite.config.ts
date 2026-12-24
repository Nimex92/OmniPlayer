import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';
import tailwindcss from '@tailwindcss/vite';

/** En desarrollo, la API corre aparte (`pnpm dev:api`, puerto 3000). `ws`: también el canal de dispositivos. */
const api = { '/api': { target: process.env.OMNIPLAYER_API ?? 'http://localhost:3000', xfwd: true, ws: true } };

export default defineConfig({
  plugins: [react(), tailwindcss()],
  server: { proxy: api },
  preview: { proxy: api },
});
