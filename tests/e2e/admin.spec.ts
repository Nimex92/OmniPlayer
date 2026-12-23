import { expect, test } from '@playwright/test';
import { login } from './helpers.ts';

test('el administrador invita a un familiar, que crea su cuenta y no ve la administración', async ({ page, browser }) => {
  await login(page);
  await page.getByRole('link', { name: 'Administración' }).first().click();
  await page.getByRole('link', { name: 'Usuarios' }).click();
  await page.getByLabel('Correo de la persona').fill('familia@test');
  await page.getByRole('button', { name: 'Crear invitación' }).click();
  const link = page.getByRole('textbox', { name: 'Enlace de invitación' });
  await expect(link).toHaveValue(/\/invitacion\//);
  const url = await link.inputValue();
  await expect(page.getByRole('list', { name: 'Invitaciones pendientes' })).toContainText('familia@test');

  const ctx = await browser.newContext();
  const guest = await ctx.newPage();
  await guest.goto(url);
  await expect(guest.getByText('familia@test')).toBeVisible();
  await guest.getByLabel('Tu nombre').fill('Familia');
  await guest.getByLabel('Contraseña', { exact: true }).fill('clave-familia-1');
  await guest.getByLabel('Repite la contraseña').fill('clave-familia-1');
  await guest.getByRole('button', { name: 'Crear cuenta' }).click();
  await expect(guest.getByRole('list', { name: 'Accesos rápidos' })).toBeVisible();
  await expect(guest.getByRole('link', { name: 'Administración' })).toHaveCount(0);
  await guest.goto('/admin');
  await expect(guest).toHaveURL('/');
  await ctx.close();

  await page.reload();
  await expect(page.getByRole('list', { name: 'Cuentas' })).toContainText('familia@test');
});

test('el estado de la biblioteca muestra contadores y problemas', async ({ page }) => {
  await login(page);
  await page.goto('/admin/biblioteca');
  await expect(page.getByRole('heading', { name: 'Biblioteca' })).toBeVisible();
  await expect(page.getByText(/6 canciones/)).toBeVisible();
  await page.getByRole('button', { name: 'Volver a escanear' }).click();
  await expect(page.getByText(/Último escaneo/)).toBeVisible();
  await expect(page.getByText('No hay archivos con problemas.')).toBeVisible();
});
