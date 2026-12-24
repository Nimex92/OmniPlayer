import { expect, test, type Page } from '@playwright/test';
import { createUser, login, loginAs, openAlbum } from './helpers.ts';

const songs = (page: Page) => page.getByRole('main').getByRole('list', { name: 'Canciones' });

test.describe.configure({ mode: 'serial' });

let listName = '';
let listId = '';
let ownerName = '';

test('hacer pública una lista avisa y sale en tu perfil', async ({ page }) => {
  await login(page);
  await page.getByRole('button', { name: 'Crear lista' }).click();
  await expect(page.getByRole('heading', { level: 1, name: /^Mi lista n\.º \d+$/ })).toBeVisible();
  listName = (await page.getByRole('heading', { level: 1 }).textContent())!;
  listId = page.url().split('/listas/')[1]!;
  await openAlbum(page, 'Hybrid Theory');
  await songs(page).getByRole('listitem').filter({ hasText: 'Papercut' }).getByRole('button', { name: 'Más opciones de Papercut' }).click();
  await page.getByRole('menu').getByRole('menuitem', { name: 'Añadir a lista' }).click();
  await page.getByRole('menu').getByRole('menuitem', { name: listName }).click();
  await expect(page.getByRole('status').filter({ hasText: `Añadida a «${listName}»` })).toBeVisible();

  await page.goto(`/listas/${listId}`);
  const toggle = page.getByRole('switch', { name: 'Pública' });
  await expect(toggle).toHaveAttribute('aria-checked', 'false');
  await toggle.click();
  const dialog = page.getByRole('dialog', { name: '¿Hacer pública esta lista?' });
  await expect(dialog).toContainText('La verán todas las personas de este servidor.');
  await dialog.getByRole('button', { name: 'Hacer pública' }).click();
  await expect(toggle).toHaveAttribute('aria-checked', 'true');

  await page.goto('/perfil');
  ownerName = (await page.getByRole('heading', { level: 1 }).textContent())!;
  await expect(page.getByRole('list', { name: 'Listas públicas' })).toContainText(listName);
  await expect(page.getByText('1 lista pública')).toBeVisible();
});

test('otra persona la encuentra, la escucha y la guarda', async ({ browser }) => {
  createUser('dani@test', 'Dani');
  const page = await loginAs(browser, 'dani@test');
  await page.goto(`/buscar?q=${encodeURIComponent(ownerName)}`);
  await page.getByRole('list', { name: 'Personas' }).getByRole('link', { name: new RegExp(ownerName) }).click();
  await page.getByRole('list', { name: 'Listas públicas' }).getByRole('link', { name: new RegExp(listName) }).click();
  await expect(page.getByRole('heading', { level: 1, name: listName })).toBeVisible();
  await expect(page.getByRole('main').getByRole('link', { name: ownerName })).toBeVisible();
  await expect(page.getByRole('main')).toContainText(`de ${ownerName}`);
  await expect(page.getByRole('switch', { name: 'Pública' })).toHaveCount(0);
  await expect(page.getByRole('button', { name: /^Más opciones de la lista/ })).toHaveCount(0);
  await songs(page).getByRole('listitem').filter({ hasText: 'Papercut' }).getByRole('button', { name: 'Más opciones de Papercut' }).click();
  await expect(page.getByRole('menuitem', { name: 'Quitar de esta lista' })).toHaveCount(0);
  await page.keyboard.press('Escape');

  const save = page.getByRole('button', { name: 'Guardar en tu biblioteca' });
  await expect(save).toHaveAttribute('aria-pressed', 'false');
  await save.click();
  await expect(page.getByRole('button', { name: 'Quitar de tu biblioteca' })).toHaveAttribute('aria-pressed', 'true');
  const library = page.getByRole('list', { name: 'Tu biblioteca', exact: true });
  await expect(library.getByRole('link', { name: new RegExp(`${listName}.*de ${ownerName}`) })).toBeVisible();

  await page.goto(`/buscar?q=${encodeURIComponent(listName)}`);
  await expect(page.getByRole('list', { name: 'Listas', exact: true }).getByRole('link', { name: new RegExp(listName) })).toBeVisible();
  await page.context().close();
});

test('si vuelve a ser privada, desaparece', async ({ page, browser }) => {
  const dani = await loginAs(browser, 'dani@test');
  await login(page);
  await page.goto(`/listas/${listId}`);
  const toggle = page.getByRole('switch', { name: 'Pública' });
  await expect(toggle).toHaveAttribute('aria-checked', 'true');
  await toggle.click(); // apagar no pide confirmación
  await expect(toggle).toHaveAttribute('aria-checked', 'false');
  await expect(page.getByRole('status').filter({ hasText: 'Ahora la lista es privada' })).toBeVisible();

  await dani.reload();
  await expect(dani.getByRole('list', { name: 'Tu biblioteca', exact: true }).getByRole('link', { name: new RegExp(listName) })).toHaveCount(0);
  await dani.goto(`/listas/${listId}`);
  await expect(dani.getByText('No existe esa lista.')).toBeVisible();
  await dani.context().close();
});
