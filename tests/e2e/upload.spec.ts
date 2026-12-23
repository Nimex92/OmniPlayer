import { expect, test } from '@playwright/test';
import { mkdtempSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { makeAudio } from '../fixtures/make-audio.ts';
import { login } from './helpers.ts';

test('subir dos canciones las añade a la biblioteca', async ({ page }) => {
  const dir = mkdtempSync(join(tmpdir(), 'omniplayer-up-'));
  const a = makeAudio(dir, 'Subida 1.flac', { seconds: 1, freq: 910, tags: { title: 'Subida uno', artist: 'Banda Nueva', album: 'Disco Subido' } });
  const b = makeAudio(dir, 'Subida 2.mp3', { format: 'mp3', seconds: 1, freq: 930, tags: { title: 'Subida dos', artist: 'Banda Nueva', album: 'Disco Subido' } });

  await login(page);
  await page.goto('/admin/subir');
  await page.getByLabel('Elegir archivos').setInputFiles([a, b]);
  const list = page.getByRole('list', { name: 'Subidas' });
  await expect(list.getByRole('listitem')).toHaveCount(2);
  await expect(list).toContainText('Añadida en Banda Nueva/Disco Subido/Subida 1.flac');
  await expect(list).toContainText('Añadida en Banda Nueva/Disco Subido/Subida 2.mp3');

  await page.getByRole('link', { name: 'Inicio' }).click();
  await expect(page.getByRole('list', { name: 'Añadidos hace poco' }).getByRole('link', { name: /Disco Subido/ })).toBeVisible();
});

test('un archivo que no es música se rechaza con el motivo', async ({ page }) => {
  await login(page);
  await page.goto('/admin/subir');
  await page.getByLabel('Elegir archivos').setInputFiles({ name: 'notas.txt', mimeType: 'text/plain', buffer: Buffer.from('hola') });
  await expect(page.getByRole('list', { name: 'Subidas' })).toContainText('Rechazada: Formato no admitido.');
});
