import { expect, test } from '@playwright/test';
import { login, openAlbum } from './helpers.ts';

test.beforeEach(async ({ page }) => login(page));

test('el inicio muestra los álbumes añadidos con su carátula', async ({ page }) => {
  const grid = page.getByRole('list', { name: 'Añadidos hace poco' });
  await expect(grid.getByRole('listitem')).toHaveCount(4);
  const hybrid = grid.getByRole('link', { name: /Hybrid Theory/ });
  await expect(hybrid).toBeVisible();
  const img = grid.getByRole('listitem').filter({ hasText: 'Hybrid Theory' }).locator('img');
  await expect(img).toHaveJSProperty('complete', true);
  expect(await img.evaluate((i: HTMLImageElement) => i.naturalWidth)).toBeGreaterThan(0);
});

test('la ficha de un álbum lista sus pistas en orden', async ({ page }) => {
  await openAlbum(page, 'Hybrid Theory');
  const rows = page.getByRole('list', { name: 'Canciones' }).getByRole('listitem');
  await expect(rows).toHaveCount(2);
  await expect(rows.nth(0)).toContainText('Papercut');
  await expect(rows.nth(1)).toContainText('One Step Closer');
});

test('la ficha de un artista tiene sus populares y su discografía', async ({ page }) => {
  const library = page.getByRole('list', { name: 'Tu biblioteca', exact: true });
  await page.getByRole('button', { name: 'Artistas' }).click();
  await expect(library.getByRole('link', { name: /Hybrid Theory/ })).toHaveCount(0);
  await library.getByRole('link', { name: /Linkin Park/ }).click();
  await expect(page.getByRole('heading', { level: 1, name: 'Linkin Park' })).toBeVisible();
  await expect(page.getByRole('list', { name: 'Canciones' }).getByRole('listitem')).not.toHaveCount(0);
  const albums = page.getByRole('main').getByRole('list', { name: 'Álbumes' }).getByRole('listitem');
  await expect(albums).toHaveCount(2);
});

test('buscar sin acentos encuentra al artista', async ({ page }) => {
  await page.getByRole('searchbox', { name: 'Buscar' }).fill('nandu');
  await expect(page).toHaveURL(/\/buscar\?q=nandu/);
  await expect(page.getByRole('heading', { name: 'Resultado principal' })).toBeVisible();
  await expect(page.getByRole('main').getByRole('link', { name: /Ñandú/ }).first()).toBeVisible();
});

test('una búsqueda sin resultados lo dice', async ({ page }) => {
  await page.getByRole('searchbox', { name: 'Buscar' }).fill('zzzzzz');
  await expect(page.getByText('No hay nada con «zzzzzz» en la biblioteca.')).toBeVisible();
});

test('la lista de álbumes se puede ordenar por los añadidos hace poco', async ({ page }) => {
  await page.goto('/albumes');
  const recent = page.getByRole('button', { name: 'Añadidos hace poco' });
  await expect(page.getByRole('button', { name: 'A–Z' })).toHaveAttribute('aria-pressed', 'true');
  await recent.click();
  await expect(recent).toHaveAttribute('aria-pressed', 'true');
  await expect(page).toHaveURL(/\/albumes\?orden=recientes/);
  await expect(page.getByRole('main').getByRole('list', { name: 'Álbumes' }).getByRole('listitem')).not.toHaveCount(0);
});
