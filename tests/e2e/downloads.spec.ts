import { expect, test, type Page } from '@playwright/test';
import { ADMIN } from './env.ts';
import { db, login, openAlbum } from './helpers.ts';

const player = (page: Page) => page.getByRole('region', { name: 'Reproductor' });
const songs = (page: Page) => page.getByRole('main').getByRole('list', { name: 'Canciones' });
const FAMILY = 'oyente@test'; // distinto del «familia@test» que crea admin.spec con otra contraseña

test.beforeAll(() => {
  const d = db();
  d.prepare(
    "INSERT OR IGNORE INTO users (id, email, name, role, password_hash, created_at) SELECT 'oyente1', ?, 'Oyente', 'user', password_hash, 0 FROM users WHERE email = ?",
  ).run(FAMILY, ADMIN.email);
  d.close();
});

test('familia: en un artista de fuera, el play es el fragmento de 30 s y pausa lo que suena', async ({ page }) => {
  await login(page, FAMILY, ADMIN.password);
  await openAlbum(page, 'Hybrid Theory');
  await songs(page).getByRole('button', { name: /^Papercut/ }).click();
  await expect(player(page).getByRole('button', { name: 'Pausar' })).toBeVisible();

  await page.getByRole('link', { name: 'OmniPlayer' }).click();
  const shelf = page.getByRole('list', { name: 'Descubre fuera de tu biblioteca' });
  await expect(shelf).toContainText('Evanescence');
  await expect(shelf.getByRole('link', { name: /^Sum 41/ })).toHaveCount(0); // ya está en la biblioteca
  await shelf.getByRole('link', { name: /Evanescence/ }).click();
  await expect(page.getByRole('heading', { level: 1, name: 'Evanescence' })).toBeVisible();

  const tracks = page.getByRole('main').getByRole('list', { name: 'Canciones de Evanescence' });
  await tracks.getByRole('button', { name: 'Escuchar fragmento de Bring Me to Life' }).click();
  await expect(tracks.getByRole('button', { name: 'Pausar fragmento de Bring Me to Life' })).toBeVisible();
  await expect(player(page).getByRole('button', { name: 'Reproducir' })).toBeVisible(); // el principal, en pausa
  await expect(tracks.getByRole('button', { name: /^Reproducir/ })).toHaveCount(0); // no descarga
  await page.goto('/admin/descargas');
  await expect(page).not.toHaveURL(/descargas/); // ni ve la administración
});

test('buscador: pastillas para ver todo, solo tu biblioteca o solo lo de fuera (y se recuerda)', async ({ page }) => {
  await login(page);
  await page.goto('/buscar?q=going%20under');
  const main = page.getByRole('main');
  const show = main.getByRole('radiogroup', { name: 'Mostrar' });
  const outside = main.getByRole('list', { name: 'Canciones fuera de tu biblioteca' });
  await expect(show.getByRole('radio', { name: 'Todo' })).toBeChecked();
  await expect(main.getByText('No hay nada con «going under» en la biblioteca.')).toBeVisible();
  await expect(outside).toContainText('Going Under');

  await show.getByText('Fuera de tu biblioteca', { exact: true }).click();
  await expect(show.getByRole('radio', { name: 'Fuera de tu biblioteca' })).toBeChecked();
  await expect(outside).toContainText('Going Under');
  await expect(main.getByText('No hay nada con «going under» en la biblioteca.')).toHaveCount(0);

  // Se queda para la próxima búsqueda.
  await page.goto('/buscar?q=bring%20me');
  await expect(show.getByRole('radio', { name: 'Fuera de tu biblioteca' })).toBeChecked();
  await expect(outside).toContainText('Bring Me to Life');

  await show.getByText('Tu biblioteca', { exact: true }).click();
  await expect(outside).toHaveCount(0);
  await expect(main.getByText('No hay nada con «bring me» en la biblioteca.')).toBeVisible();
  await show.getByText('Todo', { exact: true }).click();
  await expect(outside).toContainText('Bring Me to Life');
});

test('buscador: lo de fuera enseña 25 y «Mostrar más» va enseñando el resto', async ({ page }) => {
  await login(page);
  await page.goto('/buscar?q=relleno');
  const main = page.getByRole('main');
  const outside = main.getByRole('list', { name: 'Canciones fuera de tu biblioteca' });
  await expect(outside.getByRole('listitem')).toHaveCount(10); // con «Todo», solo un adelanto
  await main.getByRole('radiogroup', { name: 'Mostrar' }).getByText('Fuera de tu biblioteca', { exact: true }).click();
  await expect(outside.getByRole('listitem')).toHaveCount(25);
  const more = main.getByRole('button', { name: 'Mostrar más' });
  for (const n of [50, 75, 100]) {
    await more.click();
    await expect(outside.getByRole('listitem')).toHaveCount(n);
  }
  await expect(more).toHaveCount(0);
  await expect(outside).toContainText('Relleno 100');
  await main.getByRole('radiogroup', { name: 'Mostrar' }).getByText('Todo', { exact: true }).click();
});

test('admin: una que no se encuentra en YouTube se descarga con el enlace que pegues', async ({ page }) => {
  await login(page);
  await page.goto('/buscar?q=self%20esteem');
  const outside = page.getByRole('main').getByRole('list', { name: 'Canciones fuera de tu biblioteca' });
  await outside.getByRole('button', { name: 'Reproducir Self Esteem' }).click();
  await expect(page.getByRole('status').filter({ hasText: 'No se ha podido descargar «Self Esteem»' })).toBeVisible({ timeout: 15_000 });

  await page.goto('/admin/descargas');
  const list = page.getByRole('list', { name: 'Descargas' });
  await expect(list).toContainText('No he encontrado en YouTube «Self Esteem»');
  await list.getByRole('button', { name: 'Descargar Self Esteem con un enlace' }).click();
  const dialog = page.getByRole('dialog', { name: 'Descargar con un enlace' });
  await expect(dialog).toContainText('Self Esteem');
  await dialog.getByLabel('Enlace de YouTube').fill('https://www.youtube.com/watch?v=yt-self-esteem-buena&list=RDx&start_radio=1');
  await dialog.getByRole('button', { name: 'Descargar' }).click();
  await expect(dialog).toHaveCount(0);
  await expect(page.getByRole('status').filter({ hasText: 'Descargando «Self Esteem» con tu enlace' })).toBeVisible();
  await expect(list).toContainText('The Offspring/Smash/', { timeout: 20_000 });
  await expect(list).not.toContainText('No he encontrado en YouTube');
  await expect(list.getByRole('button', { name: 'Cambiar el audio de Self Esteem' })).toBeVisible();
  expect(db().prepare("SELECT youtube_id FROM downloads WHERE title = 'Self Esteem'").all()).toEqual([{ youtube_id: 'yt-self-esteem-buena' }]);

  // Se deja la biblioteca como estaba, que otras pruebas cuentan los álbumes.
  await expect(list).toContainText(/(Con|Sin) videoclip/, { timeout: 20_000 });
  await list.getByRole('button', { name: 'Borrar Self Esteem de la biblioteca' }).click();
  await page.getByRole('dialog').getByRole('button', { name: 'Borrar' }).click();
  await expect(page.getByRole('status').filter({ hasText: '«Self Esteem» borrada de la biblioteca' })).toBeVisible();
});

test('admin: en el buscador, el play de una de fuera la descarga, suena y queda en la biblioteca; luego se borra', async ({ page }) => {
  await login(page);
  await page.goto('/buscar?q=going%20under');
  const outside = page.getByRole('main').getByRole('list', { name: 'Canciones fuera de tu biblioteca' });
  await expect(outside).toContainText('Evanescence • Fallen');
  await outside.getByRole('button', { name: 'Reproducir Going Under' }).click();
  await expect(page.getByRole('status', { name: 'Descarga en curso' })).toContainText('Going Under');
  await expect(player(page)).toContainText('Going Under', { timeout: 15_000 });
  await expect(player(page).getByRole('button', { name: 'Pausar' })).toBeVisible();
  await expect(page.getByRole('status', { name: 'Descarga en curso' })).toHaveCount(0);

  // Ya es de la biblioteca: sale arriba y no «fuera».
  await page.reload();
  await expect(songs(page)).toContainText('Going Under');
  await expect(outside).toHaveCount(0);

  await page.goto('/admin/descargas');
  const list = page.getByRole('list', { name: 'Descargas' });
  await expect(list).toContainText('Evanescence/Fallen/02 - Going Under.m4a');

  // Si no era la buena, se cambia el audio pegando el enlace de otro vídeo (el de una lista también vale).
  await list.getByRole('button', { name: 'Cambiar el audio de Going Under' }).click();
  const change = page.getByRole('dialog', { name: 'Cambiar el audio' });
  await change.getByLabel('Enlace de YouTube').fill('https://vimeo.com/123');
  await change.getByRole('button', { name: 'Cambiar' }).click();
  await expect(change).toContainText('Pega un enlace de YouTube.');
  await change.getByLabel('Enlace de YouTube').fill('https://www.youtube.com/watch?v=yt-version-buena&list=RDyt-version-buena&start_radio=1');
  await expect(change).not.toContainText('Pega un enlace de YouTube.');
  await change.getByRole('button', { name: 'Cambiar' }).click();
  await expect(change).toHaveCount(0);
  await expect(page.getByRole('status').filter({ hasText: 'Cambiando «Going Under»' })).toBeVisible();
  await expect(list.getByRole('link', { name: 'Ver en YouTube el vídeo de Going Under' })).toHaveAttribute('href', /v=yt-version-buena$/);
  await expect(list.getByRole('button', { name: 'Borrar Going Under de la biblioteca' })).toBeVisible({ timeout: 15_000 });
  await expect(list).toContainText('Evanescence/Fallen/02 - Going Under.m4a');
  await expect(list).toContainText('Con videoclip', { timeout: 15_000 });

  // El videoclip va aparte: se cambia por otro (se comprueba que suena igual) o se quita.
  await list.getByRole('button', { name: 'Cambiar el videoclip de Going Under' }).click();
  const clip = page.getByRole('dialog', { name: 'Cambiar el videoclip' });
  await clip.getByLabel('Enlace de YouTube').fill('https://youtu.be/clip-version-buena');
  await clip.getByRole('button', { name: 'Cambiar' }).click();
  await expect(page.getByRole('status').filter({ hasText: 'Poniendo el videoclip de «Going Under»' })).toBeVisible();
  // Hasta que el nuevo esté puesto puede seguir viéndose «Con videoclip» por el de antes: se mira lo guardado.
  await expect
    .poll(() => db().prepare("SELECT v.youtube_id AS youtube_id FROM videos v JOIN downloads d ON d.track_id = v.track_id WHERE d.title = 'Going Under'").get(), { timeout: 15_000 })
    .toEqual({ youtube_id: 'clip-version-buena' });
  await expect(list).toContainText('Con videoclip', { timeout: 15_000 });
  await list.getByRole('button', { name: 'Cambiar el videoclip de Going Under' }).click();
  await clip.getByRole('button', { name: 'Quitar el videoclip' }).click();
  await expect(list).toContainText('Sin videoclip');

  await list.getByRole('button', { name: 'Borrar Going Under de la biblioteca' }).click();
  await page.getByRole('dialog').getByRole('button', { name: 'Borrar' }).click();
  await expect(page.getByRole('status').filter({ hasText: '«Going Under» borrada de la biblioteca' })).toBeVisible();
  await expect(page.getByText('Todavía no se ha descargado nada')).toBeVisible();
});

test('admin: en un artista de fuera, el play descarga; se borra desde el «⋯» de la canción', async ({ page }) => {
  await login(page);
  await page.goto('/descubre/94');
  const tracks = page.getByRole('main').getByRole('list', { name: 'Canciones de Evanescence' });
  await tracks.getByRole('button', { name: 'Reproducir Bring Me to Life' }).click();
  await expect(player(page)).toContainText('Bring Me to Life', { timeout: 15_000 });
  await expect(tracks.getByRole('listitem').filter({ hasText: 'Bring Me to Life' })).toContainText('En tu biblioteca');

  // Su videoclip llega después, ya sonando: en el reproductor en grande sustituye a la portada.
  await player(page).getByRole('button', { name: 'Abrir reproductor' }).click();
  const now = page.getByRole('dialog', { name: 'Reproduciendo' });
  const clip = now.locator('video[aria-label="Videoclip de Bring Me to Life"]');
  await expect(clip).toHaveCSS('opacity', '1', { timeout: 30_000 });
  await expect.poll(() => clip.evaluate((v: HTMLVideoElement) => !v.paused && v.currentTime > 0)).toBe(true);
  // El clip va de fondo arriba, a todo lo ancho, y se difumina hacia los controles; la portada se aparta.
  await expect(now.getByRole('img', { name: 'Carátula de Fallen' })).toBeHidden();
  const box = (await clip.boundingBox())!;
  expect(box.x).toBeLessThanOrEqual(0);
  expect(box.width).toBeGreaterThanOrEqual(page.viewportSize()!.width);
  // Degradado continuo: opaco solo en el borde de arriba y transparente del todo en el de abajo, sin tramo fijo.
  const mask = await clip.evaluate((v) => getComputedStyle(v).maskImage);
  expect(mask).toMatch(/^linear-gradient\(.*0%, .*100%\)$/);
  expect(mask.match(/%/g)).toHaveLength(2);
  // Con clip, en escritorio los controles van en el centro de la pantalla (en horizontal y en vertical).
  const centred = async () => {
    // El bloque de controles: del título a la fila de botones.
    const top = (await now.getByRole('heading', { name: 'Bring Me to Life' }).boundingBox())!;
    const b = (await now.getByRole('button', { name: 'Pausar' }).boundingBox())!;
    const vp = page.viewportSize()!;
    expect(Math.abs(b.x + b.width / 2 - vp.width / 2)).toBeLessThanOrEqual(4);
    expect(Math.abs((top.y + b.y + b.height) / 2 - vp.height / 2)).toBeLessThanOrEqual(vp.height * 0.03);
  };
  await centred();
  // En el móvil, en cambio, abajo del todo (centrados en horizontal), con el vídeo encima.
  await page.setViewportSize({ width: 390, height: 844 });
  const b = (await now.getByRole('button', { name: 'Pausar' }).boundingBox())!;
  expect(Math.abs(b.x + b.width / 2 - 195)).toBeLessThanOrEqual(4);
  expect(844 - (b.y + b.height)).toBeLessThanOrEqual(80);
  await page.setViewportSize({ width: 1280, height: 720 });
  // Apagado el ajuste, vuelve la portada y no se pide el vídeo.
  await now.getByRole('switch', { name: /Videoclips/ }).uncheck({ force: true });
  await expect(clip).toHaveCount(0);
  await expect(now.getByRole('img', { name: 'Carátula de Fallen' })).toBeVisible();
  await now.getByRole('switch', { name: /Videoclips/ }).check({ force: true });
  await now.getByRole('button', { name: 'Cerrar reproductor' }).click();

  await openAlbum(page, 'Fallen');
  await songs(page).getByRole('button', { name: 'Más opciones de Bring Me to Life' }).click();
  await page.getByRole('menuitem', { name: 'Borrar de la biblioteca' }).click();
  await page.getByRole('dialog').getByRole('button', { name: 'Borrar' }).click();
  await expect(page.getByRole('status').filter({ hasText: '«Bring Me to Life» borrada de la biblioteca' })).toBeVisible();
  // Tus archivos de siempre no tienen esa opción.
  await openAlbum(page, 'Hybrid Theory');
  await songs(page).getByRole('button', { name: 'Más opciones de Papercut' }).click();
  await expect(page.getByRole('menuitem', { name: 'Ir al álbum' })).toBeVisible();
  await expect(page.getByRole('menuitem', { name: 'Borrar de la biblioteca' })).toHaveCount(0);
});
