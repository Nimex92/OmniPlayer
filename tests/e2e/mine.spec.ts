import { expect, test, type Page } from '@playwright/test';
import { ADMIN } from './env.ts';
import { login, openAlbum } from './helpers.ts';

const player = (page: Page) => page.getByRole('region', { name: 'Reproductor' });
const library = (page: Page) => page.getByRole('list', { name: 'Tu biblioteca', exact: true });
const songs = (page: Page) => page.getByRole('main').getByRole('list', { name: 'Canciones' });

/** Abre el menú «⋯» de una canción de la lista que se ve. */
async function trackMenu(page: Page, title: string) {
  await songs(page).getByRole('listitem').filter({ hasText: title }).getByRole('button', { name: `Más opciones de ${title}` }).click();
  return page.getByRole('menu');
}

test.beforeEach(async ({ page }) => login(page));

test('me gusta desde el reproductor: sale en «Tus me gusta» y se recuerda al recargar', async ({ page }) => {
  await openAlbum(page, 'Hybrid Theory');
  await songs(page).getByRole('button', { name: /^Papercut/ }).click();
  const like = player(page).getByRole('button', { name: 'Me gusta' });
  await expect(like).toHaveAttribute('aria-pressed', 'false');
  await like.click();
  await expect(like).toHaveAttribute('aria-pressed', 'true');
  await library(page).getByRole('link', { name: /Tus me gusta/ }).click();
  await expect(page.getByRole('heading', { level: 1, name: 'Tus me gusta' })).toBeVisible();
  await expect(songs(page)).toContainText('Papercut');
  await page.reload();
  await expect(songs(page)).toContainText('Papercut');
  // Al reproducir desde aquí, la vista ampliada dice de dónde viene.
  await songs(page).getByRole('button', { name: /^Papercut/ }).click();
  await player(page).getByRole('button', { name: 'Abrir reproductor' }).click();
  const now = page.getByRole('dialog', { name: 'Reproduciendo' });
  await expect(now.getByRole('link', { name: /Reproduciendo desde la lista\s*Tus me gusta/ })).toBeVisible();
  await now.getByRole('button', { name: 'Cerrar reproductor' }).click();
  // Quitarlo desde el menú de la canción.
  const menu = await trackMenu(page, 'Papercut');
  await menu.getByRole('menuitem', { name: 'Quitar de Tus me gusta' }).click();
  await expect(songs(page)).toHaveCount(0);
});

test('crear una lista, añadir desde un álbum, ordenar, quitar, renombrar y borrar', async ({ page }) => {
  await page.getByRole('button', { name: 'Crear lista' }).click();
  await expect(page.getByRole('heading', { level: 1, name: /^Mi lista n\.º \d+$/ })).toBeVisible();
  const listName = (await page.getByRole('heading', { level: 1 }).textContent())!;
  await expect(page.getByText('Esta lista está vacía')).toBeVisible();

  // Añadir dos canciones desde el álbum.
  await openAlbum(page, 'Hybrid Theory');
  for (const title of ['One Step Closer', 'Papercut']) {
    const menu = await trackMenu(page, title);
    await menu.getByRole('menuitem', { name: 'Añadir a lista' }).click();
    await page.getByRole('menu').getByRole('menuitem', { name: listName }).click();
    await expect(page.getByRole('status').filter({ hasText: `Añadida a «${listName}»` })).toBeVisible();
  }

  await library(page).getByRole('link', { name: new RegExp(listName) }).click();
  const rows = songs(page).getByRole('listitem');
  await expect(rows).toHaveCount(2);
  await expect(rows.nth(0)).toContainText('One Step Closer');

  // Subir Papercut al primer puesto.
  await (await trackMenu(page, 'Papercut')).getByRole('menuitem', { name: 'Subir' }).click();
  await expect(rows.nth(0)).toContainText('Papercut');
  await page.reload();
  await expect(rows.nth(0)).toContainText('Papercut');

  // Quitar una.
  await (await trackMenu(page, 'One Step Closer')).getByRole('menuitem', { name: 'Quitar de esta lista' }).click();
  await expect(rows).toHaveCount(1);

  // Renombrar.
  await page.getByRole('button', { name: `Más opciones de la lista ${listName}` }).click();
  await page.getByRole('menuitem', { name: 'Cambiar nombre' }).click();
  const dialog = page.getByRole('dialog', { name: 'Cambiar nombre' });
  await dialog.getByLabel('Nombre').fill('Para correr');
  await dialog.getByRole('button', { name: 'Guardar' }).click();
  await expect(page.getByRole('heading', { level: 1, name: 'Para correr' })).toBeVisible();
  await expect(library(page)).toContainText('Para correr');

  // Reproducir la lista entera.
  await page.getByRole('main').getByRole('button', { name: 'Reproducir', exact: true }).click();
  await expect(player(page)).toContainText('Papercut');

  // Borrar.
  await page.getByRole('button', { name: 'Más opciones de la lista Para correr' }).click();
  await page.getByRole('menuitem', { name: 'Borrar lista' }).click();
  await page.getByRole('dialog', { name: 'Borrar lista' }).getByRole('button', { name: 'Borrar' }).click();
  await expect(page).toHaveURL(/\/$/);
  await expect(library(page)).not.toContainText('Para correr');
});

test('añadir un álbum entero a una lista nueva desde su menú', async ({ page }) => {
  await openAlbum(page, 'Hybrid Theory');
  await page.getByRole('button', { name: 'Más opciones de Hybrid Theory' }).click();
  await page.getByRole('menuitem', { name: 'Añadir a lista' }).click();
  await page.getByRole('menuitem', { name: 'Nueva lista' }).click();
  await expect(page.getByRole('status').filter({ hasText: /Añadidas 2 canciones a «Mi lista n\.º \d+»/ })).toBeVisible();
});

test('seguir por donde iba en otro dispositivo, en pausa y en la misma canción', async ({ page, browser }) => {
  await openAlbum(page, 'Hybrid Theory');
  const saved = page.waitForResponse((r) => r.url().endsWith('/api/v1/me/playback') && r.request().method() === 'PUT');
  await songs(page).getByRole('button', { name: /^One Step Closer/ }).click();
  await saved;
  // Este dispositivo ya no está (si siguiera abierto, el otro haría de mando).
  await page.close();

  const ctx = await browser.newContext();
  const other = await ctx.newPage();
  await login(other, ADMIN.email, ADMIN.password);
  await expect(player(other)).toContainText('One Step Closer');
  await expect(player(other).getByRole('button', { name: 'Reproducir' })).toBeVisible();
  expect(await other.evaluate(() => document.querySelector('audio')?.paused)).toBe(true);
  await player(other).getByRole('button', { name: 'Reproducir' }).click();
  await expect.poll(() => other.evaluate(() => document.querySelector('audio')?.paused)).toBe(false);
  await ctx.close();
});

test('y al revés: lo que suena en el otro dispositivo gana al recargar este, aunque este estuviera en pausa', async ({ page, browser }) => {
  const putPlayback = (p: Page) => p.waitForResponse((r) => r.url().endsWith('/api/v1/me/playback') && r.request().method() === 'PUT');
  // Este dispositivo: suena una y se pausa.
  await openAlbum(page, 'Hybrid Theory');
  let saved = putPlayback(page);
  await songs(page).getByRole('button', { name: /^One Step Closer/ }).click();
  await saved;
  saved = putPlayback(page);
  await player(page).getByRole('button', { name: 'Pausar' }).click();
  await saved;

  // El otro: recupera, cambia de canción y suena.
  const ctx = await browser.newContext();
  const other = await ctx.newPage();
  await login(other, ADMIN.email, ADMIN.password);
  await expect(player(other)).toContainText('One Step Closer');
  await openAlbum(other, 'Hybrid Theory');
  // `other` hace de mando: la canción suena (y se guarda) en este.
  saved = putPlayback(page);
  await songs(other).getByRole('button', { name: /^Papercut/ }).click();
  await saved;
  await ctx.close();

  // De vuelta aquí: al recargar debe aparecer Papercut, no lo viejo de este dispositivo.
  await page.reload();
  await expect(player(page)).toContainText('Papercut');
});
