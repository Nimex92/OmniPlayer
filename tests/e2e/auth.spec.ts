import { expect, test } from '@playwright/test';
import { ADMIN } from './env.ts';
import { db, login } from './helpers.ts';

test('el administrador entra y ve sus álbumes', async ({ page }) => {
  await login(page);
  await expect(page).toHaveURL('/');
});

test('una contraseña incorrecta muestra el error', async ({ page }) => {
  await page.goto('/entrar');
  await page.getByLabel('Correo').fill(ADMIN.email);
  await page.getByLabel('Contraseña').fill('no-es-esta');
  await page.getByRole('button', { name: 'Entrar' }).click();
  await expect(page.getByRole('alert')).toHaveText('Correo o contraseña incorrectos.');
});

test('sin sesión manda a entrar y vuelve a la página pedida', async ({ page }) => {
  await page.goto('/artistas');
  await expect(page).toHaveURL(/\/entrar\?volver=%2Fartistas$/);
  await page.getByLabel('Correo').fill(ADMIN.email);
  await page.getByLabel('Contraseña').fill(ADMIN.password);
  await page.getByRole('button', { name: 'Entrar' }).click();
  await expect(page).toHaveURL('/artistas');
});

test('cerrar sesión vuelve a entrar', async ({ page }) => {
  await login(page);
  await page.getByRole('button', { name: 'Cerrar sesión' }).click();
  await expect(page).toHaveURL(/\/entrar/);
});

test('un usuario desactivado durante la sesión vuelve a entrar al navegar', async ({ page }) => {
  const d = db();
  d.prepare("INSERT OR IGNORE INTO users (id, email, name, role, password_hash, created_at) SELECT 'tmp1', 'temporal@test', 'Temporal', 'user', password_hash, 0 FROM users WHERE email = ?").run(ADMIN.email);
  d.prepare("UPDATE users SET disabled = 0 WHERE id = 'tmp1'").run();
  await login(page, 'temporal@test', ADMIN.password);
  d.prepare("UPDATE users SET disabled = 1 WHERE id = 'tmp1'").run();
  d.close();
  // Navegación dentro de la app (sin recargar) a algo que no está en caché. Puede que otra petición ya haya mandado a «Entrar»: vale igual.
  await page.evaluate(() => {
    history.pushState({}, '', '/buscar?q=papercut');
    dispatchEvent(new PopStateEvent('popstate'));
  });
  await expect(page).toHaveURL(/\/entrar\?volver=%2Fbuscar/);
});
