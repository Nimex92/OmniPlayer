import { expect, test, type Page } from '@playwright/test';
import { login, openAlbum } from './helpers.ts';

const player = (page: Page) => page.getByRole('region', { name: 'Reproductor' });
const audioState = (page: Page) =>
  page.evaluate(() => {
    const a = document.querySelector('audio');
    return a ? { paused: a.paused, src: a.src, time: a.currentTime } : null;
  });

async function playPapercut(page: Page) {
  await openAlbum(page, 'Hybrid Theory');
  await page.getByRole('list', { name: 'Canciones' }).getByRole('button', { name: /^Papercut/ }).click();
  await expect(player(page)).toContainText('Papercut');
}

test.beforeEach(async ({ page }) => login(page));

test('pulsar una canción la reproduce y la muestra en el reproductor', async ({ page }) => {
  await playPapercut(page);
  await expect.poll(async () => (await audioState(page))?.paused).toBe(false);
  await expect.poll(() => page.evaluate(() => navigator.mediaSession.metadata?.title)).toBe('Papercut');
  expect(await page.evaluate(() => navigator.mediaSession.metadata?.artist)).toBe('Linkin Park');
});

test('se registra la escucha', async ({ page }) => {
  const posted = page.waitForRequest((r) => r.url().endsWith('/api/v1/plays') && r.method() === 'POST');
  await playPapercut(page);
  expect((await posted).postDataJSON()).toMatchObject({ client: 'web' });
});

test('siguiente cambia de canción', async ({ page }) => {
  await playPapercut(page);
  await player(page).getByRole('button', { name: 'Siguiente' }).click();
  await expect(player(page)).toContainText('One Step Closer');
});

test('al acabar una canción empieza la siguiente', async ({ page }) => {
  await playPapercut(page);
  await expect(player(page)).toContainText('One Step Closer', { timeout: 8000 });
  await expect.poll(async () => (await audioState(page))?.paused).toBe(false);
});

test('pausa y continúa', async ({ page }) => {
  await playPapercut(page);
  await player(page).getByRole('button', { name: 'Pausar' }).click();
  await expect.poll(async () => (await audioState(page))?.paused).toBe(true);
  await player(page).getByRole('button', { name: 'Reproducir' }).click();
  await expect.poll(async () => (await audioState(page))?.paused).toBe(false);
});

test('con ahorro de datos se pide la versión ligera', async ({ page }) => {
  await playPapercut(page);
  await player(page).getByRole('button', { name: 'Abrir reproductor' }).click();
  const sheet = page.getByRole('dialog', { name: 'Reproduciendo' });
  await sheet.getByText('Ahorro de datos', { exact: true }).click();
  await expect(sheet.getByRole('radio', { name: 'Ahorro de datos' })).toBeChecked();
  const req = page.waitForRequest((r) => r.url().includes('/stream?quality=light'));
  await sheet.getByRole('button', { name: 'Siguiente' }).click();
  await req;
  expect(await page.evaluate(() => localStorage.getItem('op.quality'))).toBe('light');
});

test('mientras suena una canción se prepara la siguiente', async ({ page }) => {
  await page.evaluate(() => localStorage.setItem('op.quality', 'light'));
  await page.reload();
  await openAlbum(page, 'Hybrid Theory');
  const rows = page.getByRole('list', { name: 'Canciones' }).getByRole('button');
  const nextId = await page.evaluate(async () => {
    const res = await fetch('/api/v1/albums?limit=50', { credentials: 'include' });
    const { items } = (await res.json()) as { items: { id: string; title: string }[] };
    const album = items.find((a) => a.title === 'Hybrid Theory')!;
    const { tracks } = (await (await fetch(`/api/v1/albums/${album.id}`, { credentials: 'include' })).json()) as { tracks: { id: string }[] };
    return tracks[1]!.id;
  });
  const prefetch = page.waitForRequest((r) => r.url().includes(`/tracks/${nextId}/stream?quality=light`) && r.headers()['range'] === 'bytes=0-1');
  await rows.first().click();
  await prefetch;
});

test('la carátula de la barra del reproductor es pequeña y se ven título y artista', async ({ page }) => {
  await openAlbum(page, 'Hybrid Theory');
  await page.getByRole('list', { name: 'Canciones' }).getByRole('button').first().click();
  const dock = page.getByRole('region', { name: 'Reproductor' });
  const cover = dock.getByRole('button', { name: 'Abrir reproductor' }).locator('img');
  await expect(cover).toBeVisible();
  const box = (await cover.boundingBox())!;
  expect(box.width).toBeLessThanOrEqual(56);
  expect(box.height).toBeLessThanOrEqual(56);
  await expect(dock.getByText('Linkin Park', { exact: true })).toBeVisible();
});

test('el volumen cambia el del audio y se recuerda al recargar', async ({ page }) => {
  await openAlbum(page, 'Hybrid Theory');
  await page.getByRole('list', { name: 'Canciones' }).getByRole('button').first().click();
  const volume = page.getByRole('slider', { name: 'Volumen' });
  await volume.fill('0.3');
  await expect.poll(() => page.evaluate(() => (document.getElementById('omniplayer-audio') as HTMLAudioElement).volume)).toBeCloseTo(0.3, 2);
  await page.getByRole('button', { name: 'Silenciar' }).click();
  await expect.poll(() => page.evaluate(() => (document.getElementById('omniplayer-audio') as HTMLAudioElement).muted)).toBe(true);
  await page.reload(); // seguimos en la página del álbum
  await page.getByRole('list', { name: 'Canciones' }).getByRole('button').first().click();
  // Sigue en silencio (la barra marca 0) y al quitarlo vuelve al volumen de antes.
  await expect(page.getByRole('slider', { name: 'Volumen' })).toHaveValue('0');
  await page.getByRole('button', { name: 'Quitar silencio' }).click();
  await expect(page.getByRole('slider', { name: 'Volumen' })).toHaveValue('0.3');
  await expect.poll(() => page.evaluate(() => (document.getElementById('omniplayer-audio') as HTMLAudioElement).volume)).toBeCloseTo(0.3, 2);
});

test('el ▶ de la tarjeta de un álbum lo pone a sonar sin abrirlo', async ({ page }) => {
  const card = page.getByRole('list', { name: 'Álbumes' }).getByRole('listitem').filter({ hasText: 'Hybrid Theory' });
  await card.hover();
  await card.getByRole('button', { name: 'Reproducir Hybrid Theory' }).click();
  await expect(page).toHaveURL('/');
  await expect(page.getByRole('region', { name: 'Reproductor' })).toContainText('Linkin Park');
});

test('lo último que escuchas sale primero en los accesos rápidos del inicio', async ({ page }) => {
  const quick = page.getByRole('list', { name: 'Accesos rápidos' }).getByRole('listitem');
  await openAlbum(page, 'Meteora');
  const posted = page.waitForResponse((r) => r.url().endsWith('/api/v1/plays') && r.request().method() === 'POST');
  await page.getByRole('list', { name: 'Canciones' }).getByRole('button').first().click();
  await posted;
  await page.getByRole('link', { name: 'Inicio' }).click();
  await expect(quick.first()).toContainText('Meteora');
});
