import { defineConfig, devices } from '@playwright/test';
import { API_PORT, WEB_PORT } from './tests/e2e/env.ts';

export default defineConfig({
  testDir: 'tests/e2e',
  timeout: 30_000,
  expect: { timeout: 10_000 },
  workers: 1,
  fullyParallel: false,
  use: { baseURL: `http://localhost:${WEB_PORT}`, trace: 'retain-on-failure' },
  projects: [{ name: 'chromium', use: { ...devices['Desktop Chrome'], launchOptions: { args: ['--autoplay-policy=no-user-gesture-required'] } } }],
  webServer: [
    {
      command: 'node tests/e2e/start-api.ts',
      url: `http://localhost:${API_PORT}/api/v1/health`,
      reuseExistingServer: false,
      timeout: 60_000,
    },
    {
      // Compilada, como en producción (y sin las recargas de Vite al optimizar dependencias).
      command: `pnpm exec vite build --logLevel warn && pnpm exec vite preview --port ${WEB_PORT} --strictPort`,
      url: `http://localhost:${WEB_PORT}`,
      reuseExistingServer: false,
      timeout: 60_000,
      env: { OMNIPLAYER_API: `http://localhost:${API_PORT}` },
    },
  ],
});
