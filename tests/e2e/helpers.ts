import { DatabaseSync } from 'node:sqlite';
import { expect, type Page } from '@playwright/test';
import { ADMIN, E2E_DB } from './env.ts';

export async function login(page: Page, email = ADMIN.email, password = ADMIN.password) {
  await page.goto('/entrar');
  await page.getByLabel('Correo').fill(email);
  await page.getByLabel('Contraseña').fill(password);
  await page.getByRole('button', { name: 'Entrar' }).click();
  await expect(page.getByRole('list', { name: 'Accesos rápidos' })).toBeVisible();
}

/** Abre un álbum desde «Tu biblioteca» (la barra lateral). */
export async function openAlbum(page: Page, title: string) {
  await page.getByRole('list', { name: 'Tu biblioteca', exact: true }).getByRole('link', { name: new RegExp(`^${title}`) }).click();
  await expect(page.getByRole('heading', { level: 1, name: title })).toBeVisible();
}

/** Acceso directo a la base de datos de la API de pruebas (para preparar situaciones). */
export function db(): DatabaseSync {
  return new DatabaseSync(E2E_DB);
}
