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

test('descubre: artista de fuera, fragmento que pausa lo que suena, «La quiero» y lista de deseos', async ({ page }) => {
  // Algo sonando en el reproductor principal.
  await openAlbum(page, 'Hybrid Theory');
  await songs(page).getByRole('button', { name: /^Papercut/ }).click();
  await expect(player(page).getByRole('button', { name: 'Pausar' })).toBeVisible();

  await page.getByRole('link', { name: 'OmniPlayer' }).click();
  const shelf = page.getByRole('list', { name: 'Descubre fuera de tu biblioteca' });
  await expect(shelf).toContainText('Evanescence');
  await expect(shelf).not.toContainText('Sum 41'); // ya está en la biblioteca
  await shelf.getByRole('link', { name: /Evanescence/ }).click();
  await expect(page.getByRole('heading', { level: 1, name: 'Evanescence' })).toBeVisible();

  const tracks = page.getByRole('main').getByRole('list', { name: 'Canciones de Evanescence' });
  await tracks.getByRole('button', { name: 'Escuchar fragmento de Bring Me to Life' }).click();
  await expect(tracks.getByRole('button', { name: 'Pausar fragmento de Bring Me to Life' })).toBeVisible();
  await expect(player(page).getByRole('button', { name: 'Reproducir' })).toBeVisible(); // el principal, en pausa

  const want = tracks.getByRole('button', { name: 'La quiero: Bring Me to Life' });
  await expect(want).toHaveAttribute('aria-pressed', 'false');
  await want.click();
  await expect(want).toHaveAttribute('aria-pressed', 'true');
  await expect(page.getByRole('status').filter({ hasText: 'Apuntada en tu lista de deseos' })).toBeVisible();

  await page.getByRole('list', { name: 'Tu biblioteca', exact: true }).getByRole('link', { name: /Lista de deseos/ }).click();
  await expect(page.getByRole('heading', { level: 1, name: 'Lista de deseos' })).toBeVisible();
  const wishes = page.getByRole('main').getByRole('list', { name: 'Canciones deseadas' });
  await expect(wishes).toContainText('Bring Me to Life');
  await expect(wishes).toContainText('Pendiente');
  await wishes.getByRole('button', { name: 'Quitar Bring Me to Life de la lista de deseos' }).click();
  await expect(page.getByText('Apunta aquí canciones')).toBeVisible();
});
