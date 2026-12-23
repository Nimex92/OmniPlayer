import { expect, test } from '@playwright/test';
import { login } from './helpers.ts';

test.beforeEach(async ({ page }) => login(page));

test('la portada muestra los álbumes con su carátula', async ({ page }) => {
  const grid = page.getByRole('list', { name: 'Álbumes' });
  await expect(grid.getByRole('listitem')).toHaveCount(4);
  const hybrid = grid.getByRole('link', { name: /Hybrid Theory/ });
  await expect(hybrid).toBeVisible();
  const img = grid.getByRole('listitem').filter({ hasText: 'Hybrid Theory' }).locator('img');
  await expect(img).toHaveJSProperty('complete', true);
  expect(await img.evaluate((i: HTMLImageElement) => i.naturalWidth)).toBeGreaterThan(0);
});

test('la ficha de un álbum lista sus pistas en orden', async ({ page }) => {
  await page.getByRole('link', { name: /Hybrid Theory/ }).click();
  await expect(page.getByRole('heading', { level: 1, name: 'Hybrid Theory' })).toBeVisible();
  const rows = page.getByRole('list', { name: 'Canciones' }).getByRole('listitem');
  await expect(rows).toHaveCount(2);
  await expect(rows.nth(0)).toContainText('Papercut');
  await expect(rows.nth(1)).toContainText('One Step Closer');
});

test('la ficha de un artista lista sus álbumes', async ({ page }) => {
  await page.getByRole('link', { name: 'Artistas' }).first().click();
  await page.getByRole('list', { name: 'Artistas' }).getByRole('link', { name: /Linkin Park/ }).click();
  await expect(page.getByRole('heading', { level: 1, name: 'Linkin Park' })).toBeVisible();
  const albums = page.getByRole('list', { name: 'Álbumes' }).getByRole('listitem');
  await expect(albums).toHaveCount(2);
});

test('buscar sin acentos encuentra al artista', async ({ page }) => {
  await page.getByRole('link', { name: 'Buscar' }).first().click();
  await page.getByRole('searchbox', { name: 'Buscar' }).fill('nandu');
  await expect(page.getByRole('link', { name: /Ñandú/ }).first()).toBeVisible();
});

test('una búsqueda sin resultados lo dice', async ({ page }) => {
  await page.getByRole('link', { name: 'Buscar' }).first().click();
  await page.getByRole('searchbox', { name: 'Buscar' }).fill('zzzzzz');
  await expect(page.getByText('No hay nada con «zzzzzz» en la biblioteca.')).toBeVisible();
});
