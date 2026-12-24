import { execFileSync } from 'node:child_process';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { expect, test } from '@playwright/test';
import { ADMIN } from './env.ts';
import { createUser, db, login } from './helpers.ts';

test('el círculo abre tu perfil; editar nombre y foto', async ({ page }) => {
  await login(page);
  const circle = page.getByRole('link', { name: 'Tu perfil' });
  await circle.click();
  await expect(page.getByRole('heading', { level: 1, name: ADMIN.email.split('@')[0]! })).toBeVisible();
  await expect(page.getByRole('main').getByText('Perfil', { exact: true })).toBeVisible();

  await page.getByRole('button', { name: 'Editar perfil' }).click();
  const dialog = page.getByRole('dialog');
  await dialog.getByLabel('Nombre').fill('Nimex Pruebas');
  await dialog.getByRole('button', { name: 'Guardar' }).click();
  await expect(page.getByRole('heading', { level: 1, name: 'Nimex Pruebas' })).toBeVisible();
  await expect(circle).toHaveAttribute('title', 'Nimex Pruebas');

  const png = join(tmpdir(), 'omniplayer-e2e-avatar.png');
  execFileSync('ffmpeg', ['-y', '-loglevel', 'error', '-f', 'lavfi', '-i', 'color=c=purple:s=64x64', '-frames:v', '1', png]);
  await expect(circle.locator('img')).toHaveCount(0);
  await page.getByRole('button', { name: 'Editar perfil' }).click();
  await page.locator('input[type=file]').setInputFiles(png);
  await expect(circle.locator('img')).toHaveCount(1);
  await page.getByRole('button', { name: 'Quitar foto' }).click();
  await expect(circle.locator('img')).toHaveCount(0);
  await expect(circle).toContainText('N');
});

test('lo más escuchado del mes solo lo ves tú', async ({ page }) => {
  await login(page);
  const d = db();
  const me = d.prepare('SELECT id FROM users WHERE email = ?').get(ADMIN.email) as { id: string };
  const track = d.prepare("SELECT id FROM tracks WHERE title = 'Papercut'").get() as { id: string };
  d.prepare("INSERT INTO plays (user_id, track_id, started_at, ms_played, completed, client) VALUES (?, ?, ?, 40000, 1, 'web')").run(me.id, track.id, Date.now());
  d.close();
  await page.goto('/perfil');
  await expect(page.getByRole('region', { name: 'Tus canciones más escuchadas este mes' })).toContainText('Papercut');
  await expect(page.getByText('Solo lo ves tú').first()).toBeVisible();
  await expect(page.getByText(/\d+ escuchas? este mes/)).toBeVisible();
});

test('el perfil de otra persona no enseña lo suyo', async ({ page }) => {
  const id = createUser('carmen@test', 'Carmen');
  await login(page);
  await page.goto(`/perfil/${id}`);
  await expect(page.getByRole('heading', { level: 1, name: 'Carmen' })).toBeVisible();
  await expect(page.getByText('0 listas públicas')).toBeVisible();
  await expect(page.getByText('Solo lo ves tú')).toHaveCount(0);
  await expect(page.getByText('Cuenta', { exact: true })).toHaveCount(0);
  await expect(page.getByRole('button', { name: 'Editar perfil' })).toHaveCount(0);
});

test('cerrar sesión desde el perfil en el móvil', async ({ page }) => {
  await login(page);
  await page.setViewportSize({ width: 390, height: 844 });
  await page.getByRole('link', { name: 'Tu perfil' }).click();
  await page.getByRole('button', { name: 'Cerrar sesión' }).click();
  await expect(page).toHaveURL(/\/entrar/);
});
