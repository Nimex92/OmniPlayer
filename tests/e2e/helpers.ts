import { DatabaseSync } from 'node:sqlite';
import { randomUUID } from 'node:crypto';
import { expect, type Browser, type Page } from '@playwright/test';
import { hashPasswordSync } from '../../server/security.ts';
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

/** Crea una persona (usuario normal) directamente en la base de datos de pruebas; devuelve su id. */
export function createUser(email: string, name: string, password = 'pass-123456'): string {
  const id = randomUUID();
  const d = db();
  d.prepare('INSERT INTO users (id, email, name, role, password_hash, created_at) VALUES (?, ?, ?, ?, ?, ?)').run(id, email, name, 'user', hashPasswordSync(password), Date.now());
  d.close();
  return id;
}

/** Abre una sesión nueva (contexto propio) como esa persona. */
export async function loginAs(browser: Browser, email: string, password = 'pass-123456'): Promise<Page> {
  const page = await (await browser.newContext()).newPage();
  await login(page, email, password);
  return page;
}
