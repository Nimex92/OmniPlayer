import { expect, test, type Page } from '@playwright/test';
import { login, openAlbum } from './helpers.ts';

const player = (page: Page) => page.getByRole('region', { name: 'Reproductor' });
const songs = (page: Page) => page.getByRole('main').getByRole('list', { name: 'Canciones' });
const nowPlayingFrom = async (page: Page, from: RegExp) => {
  await player(page).getByRole('button', { name: 'Abrir reproductor' }).click();
  const now = page.getByRole('dialog', { name: 'Reproduciendo' });
  await expect(now.getByRole('link', { name: from })).toBeVisible();
  await now.getByRole('button', { name: 'Cerrar reproductor' }).click();
};

test.beforeEach(async ({ page }) => login(page));

test('tu mix del día: desde el inicio, con sus canciones, y suena diciendo de dónde viene', async ({ page }) => {
  await page.getByRole('list', { name: 'Hecho para ti' }).getByRole('link', { name: /Tu mix del día/ }).click();
  await expect(page.getByRole('heading', { level: 1, name: 'Tu mix del día' })).toBeVisible();
  await expect(songs(page).getByRole('listitem').first()).toBeVisible();
  await page.getByRole('main').getByRole('button', { name: 'Reproducir', exact: true }).click();
  await expect(player(page).getByRole('button', { name: 'Pausar' })).toBeVisible();
  await nowPlayingFrom(page, /Reproduciendo desde la lista\s*Tu mix del día/);
});

test('radio desde el menú de una canción', async ({ page }) => {
  await openAlbum(page, 'Hybrid Theory');
  await songs(page).getByRole('listitem').filter({ hasText: 'Papercut' }).getByRole('button', { name: 'Más opciones de Papercut' }).click();
  await page.getByRole('menuitem', { name: 'Iniciar radio' }).click();
  await expect(player(page)).toContainText('Papercut');
  await nowPlayingFrom(page, /Reproduciendo desde la radio de\s*Papercut/);
});

test('lo más escuchado: una canción escuchada entera aparece', async ({ page }) => {
  await openAlbum(page, 'Hybrid Theory');
  await songs(page).getByRole('button', { name: /^Papercut/ }).click();
  // La de prueba dura 2 s: al acabar pasa a la siguiente y la escucha queda apuntada.
  await expect(player(page)).toContainText('One Step Closer', { timeout: 10_000 });
  await page.goto('/mas-escuchado');
  await expect(page.getByRole('heading', { level: 1, name: 'Lo más escuchado' })).toBeVisible();
  await expect(songs(page)).toContainText('Papercut');
  await page.getByRole('button', { name: 'Siempre' }).click();
  await expect(songs(page)).toContainText('Papercut');
  await expect(page.getByRole('list', { name: 'Tus artistas más escuchados' })).toContainText('Linkin Park');
});
