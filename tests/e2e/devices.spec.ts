import { expect, test, type Page } from '@playwright/test';
import { createUser, loginAs, openAlbum } from './helpers.ts';

const player = (page: Page) => page.getByRole('region', { name: 'Reproductor' });
const songs = (page: Page) => page.getByRole('main').getByRole('list', { name: 'Canciones' });
const panel = (page: Page) => page.getByRole('dialog', { name: 'Dispositivos' });
const rows = (page: Page) => panel(page).getByRole('list').getByRole('listitem');
const banner = (page: Page) => player(page).getByText(/Escuchando en|Suena en otra pestaña/);
const audio = (page: Page) =>
  page.evaluate(() => {
    const a = document.querySelector('audio');
    return a ? { paused: a.paused, src: a.getAttribute('src') ? a.src : '' } : null;
  });
/** La ruta del archivo que suena, sin la calidad. */
const srcPath = (src: string | undefined) => (src ? new URL(src).pathname : '');

async function play(page: Page, album: string, title: string) {
  await openAlbum(page, album);
  await songs(page).getByRole('button', { name: new RegExp(`^${title}`) }).click();
}

async function openDevices(page: Page) {
  await player(page).getByRole('button', { name: 'Dispositivos' }).click();
  await expect(panel(page)).toBeVisible();
}

test('desde otra sesión se cambia la canción que suena aquí', async ({ browser }) => {
  createUser('lucia@test', 'Lucía');
  const a = await loginAs(browser, 'lucia@test');
  const b = await loginAs(browser, 'lucia@test');

  await play(a, 'Hybrid Theory', 'Papercut');
  await expect(player(a)).toContainText('Papercut');
  await expect(player(b)).toContainText(/Escuchando en Chrome en/);
  await expect(player(b)).toContainText('Papercut');

  // El mando pone otra canción: suena en `a`, nunca en los dos.
  const before = srcPath((await audio(a))?.src);
  await play(b, 'Meteora', 'Numb');
  await expect(player(a)).toContainText('Numb');
  await expect.poll(async () => srcPath((await audio(a))?.src)).not.toBe(before);
  await expect.poll(async () => (await audio(a))?.paused).toBe(false);
  const quiet = await audio(b);
  expect(!quiet?.src || quiet.paused).toBe(true);
  // Las canciones de prueba duran 2 s: se pausa desde el mando para que la que suena no cambie sola.
  await player(b).getByRole('button', { name: 'Pausar' }).click();
  await expect.poll(async () => (await audio(a))?.paused).toBe(true);
  // El mando ya ve lo que ha publicado `a` (y el servidor lo tiene para el traspaso).
  await expect(player(b)).toContainText('Numb');
  await expect(player(b).getByRole('button', { name: 'Reproducir' })).toBeVisible();
  const numb = srcPath((await audio(a))?.src);

  // Pasar la música a `b`.
  await openDevices(b);
  await expect(rows(b)).toHaveCount(2);
  await expect(rows(b).filter({ hasText: 'Este dispositivo' })).toHaveCount(1);
  await expect(panel(b).locator('[aria-current="true"]')).toHaveCount(1);
  await expect(panel(b).locator('[aria-current="true"]')).not.toContainText('Este dispositivo');
  await panel(b).getByRole('button', { name: /Este dispositivo/ }).click();
  await expect(panel(b)).toBeHidden();
  await expect(banner(b)).toHaveCount(0);
  await expect.poll(async () => srcPath((await audio(b))?.src)).toBe(numb);
  await expect(player(a)).toContainText(/Escuchando en Chrome en/);
  await expect.poll(async () => (await audio(a))?.paused ?? true).toBe(true);

  // Cambiar el nombre de `a`: `b` lo ve sin recargar.
  await openDevices(a);
  await panel(a).getByRole('button', { name: 'Cambiar nombre' }).click();
  await panel(a).getByLabel('Nombre del dispositivo').fill('Sobremesa-PC');
  await panel(a).getByRole('button', { name: 'Guardar' }).click();
  await expect(panel(a)).toContainText('Sobremesa-PC');
  await openDevices(b);
  await expect(panel(b)).toContainText('Sobremesa-PC');

  await a.context().close();
  await b.context().close();
});

test('dos pestañas del mismo navegador son un solo dispositivo', async ({ browser }) => {
  createUser('ines@test', 'Inés');
  const p1 = await loginAs(browser, 'ines@test');
  const p2 = await p1.context().newPage();
  await p2.goto('/');
  await expect(p2.getByRole('list', { name: 'Accesos rápidos' })).toBeVisible();

  await play(p1, 'Hybrid Theory', 'Papercut');
  await expect(player(p2)).toContainText('Suena en otra pestaña');
  await openDevices(p2);
  await expect(rows(p2)).toHaveCount(1);
  await expect(rows(p2)).toContainText('Este dispositivo');
  await expect(panel(p2).locator('[aria-current="true"]')).toHaveCount(1);

  // Se cierra la pestaña que sonaba: el equipo sigue en la lista y la otra puede seguir.
  await p1.close();
  await expect(banner(p2)).toHaveCount(0);
  await expect(player(p2).getByRole('button', { name: 'Reproducir' })).toBeVisible();
  await openDevices(p2);
  await expect(rows(p2)).toHaveCount(1);
  await expect(rows(p2)).toContainText('Este dispositivo');

  await p2.context().close();
});

test('otra cuenta no ve tus dispositivos', async ({ browser }) => {
  createUser('pablo@test', 'Pablo');
  createUser('mario@test', 'Mario');
  const pablo = await loginAs(browser, 'pablo@test');
  const mario = await loginAs(browser, 'mario@test');

  await play(pablo, 'Hybrid Theory', 'Papercut');
  await expect(player(pablo)).toContainText('Papercut');
  await play(mario, 'Pampa', 'Viento');
  await expect(player(mario)).toContainText('Viento');

  for (const page of [mario, pablo]) {
    await expect(banner(page)).toHaveCount(0);
    await openDevices(page);
    await expect(rows(page)).toHaveCount(1);
    await expect(rows(page)).toContainText('Este dispositivo');
  }

  await pablo.context().close();
  await mario.context().close();
});
