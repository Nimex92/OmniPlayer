import { existsSync, mkdirSync, readFileSync, writeFileSync } from 'node:fs';
import { join, resolve } from 'node:path';
import { beforeAll, beforeEach, describe, expect, it } from 'vitest';
import type { DownloadJob, ExternalArtist, ExternalTrack } from '../../src/api/types.ts';
import { scanLibrary } from '../../server/scanner/scan.ts';
import { makeYtdlp } from '../../server/downloads/ytdlp.ts';
import { makeAudio } from '../fixtures/make-audio.ts';
import { fakeDeezer } from '../fixtures/fake-deezer.ts';
import { makeTestApp, tmpDir } from './helpers.ts';

const FAKE = resolve('tests/fixtures/fake-ytdlp.mjs');
let t: ReturnType<typeof makeTestApp>;
let admin: { id: string; token: string };
let user: { id: string; token: string };
let scratch: string;

const call = async <T = unknown>(token: string, path: string, init: { method?: string; json?: unknown } = {}, status = 200): Promise<T> => {
  const res = await t.request(`/api/v1${path}`, { token, ...init });
  expect(res.status, `${init.method ?? 'GET'} ${path}: ${res.status === status ? '' : await res.clone().text()}`).toBe(status);
  return (res.status === 204 ? undefined : await res.json()) as T;
};
const search = async (q: string) => (await call<{ tracks: ExternalTrack[] }>(user.token, `/discover/search?q=${encodeURIComponent(q)}`)).tracks;
const start = (deezerTrackId: number) => call<DownloadJob>(admin.token, '/downloads', { method: 'POST', json: { deezerTrackId } }, 202);
const finished = async (id: string): Promise<DownloadJob> => {
  for (let i = 0; i < 400; i++) {
    const j = await call<DownloadJob>(admin.token, `/downloads/${id}`);
    if (j.status === 'done' || j.status === 'failed') return j;
    await new Promise((r) => setTimeout(r, 25));
  }
  throw new Error('la descarga no termina');
};
const ytCalls = () =>
  existsSync(process.env.FAKE_YTDLP_LOG!) ? readFileSync(process.env.FAKE_YTDLP_LOG!, 'utf8').trim().split('\n').filter(Boolean).map((l) => JSON.parse(l) as string[]) : [];

beforeAll(async () => {
  scratch = tmpDir();
  const music = tmpDir();
  makeAudio(music, 'Evanescence/Fallen/Going Under.flac', { freq: 777, seconds: 1, tags: { title: 'Going Under', artist: 'Evanescence', album: 'Fallen' } });
  t = makeTestApp({ musicDir: music, deezerFetch: fakeDeezer().fetch, ytdlp: makeYtdlp({ bin: FAKE }) });
  await scanLibrary(t.db, t.config);
  admin = await t.createUser('admin');
  user = await t.createUser();
});
beforeEach(() => {
  process.env.FAKE_YTDLP_LOG = join(scratch, `log-${Math.random()}`);
  process.env.FAKE_YTDLP_STATE = join(scratch, `state-${Math.random()}`);
  delete process.env.FAKE_YTDLP_BROKEN;
});

describe('buscar fuera de la biblioteca', () => {
  it('da las canciones de Deezer que no tienes (lo que ya tienes no sale)', async () => {
    const tracks = await search('evanescence');
    expect(tracks.map((x) => x.title)).toEqual(['Bring Me to Life']);
    expect(tracks[0]).toMatchObject({ deezerId: 9401, artist: 'Evanescence', album: 'Fallen', durationMs: 236000, trackId: null });
  });

  it('pide a Deezer hasta 100 canciones (no solo la primera página)', async () => {
    const found = await search('relleno');
    expect(found).toHaveLength(100);
    expect(found[99]!.title).toBe('Relleno 100');
  });

  it('una búsqueda vacía o de una letra no se manda a Deezer', async () => {
    await call(user.token, '/discover/search?q=e', {}, 400);
    await call(user.token, '/discover/search?q=%20%20', {}, 400);
  });
});

describe('descargar al darle al play', () => {
  it('solo los administradores pueden descargar', async () => {
    await call(user.token, '/downloads', { method: 'POST', json: { deezerTrackId: 9401 } }, 403);
  });

  it('busca en YouTube, descarga, etiqueta, coloca en Artista/Álbum y queda en la biblioteca', { timeout: 20_000 }, async () => {
    const job = await finished((await start(9401)).id);
    expect(job).toMatchObject({ status: 'done', error: null, youtubeId: 'yt-bring-me-to-life', title: 'Bring Me to Life', artist: 'Evanescence' });
    expect(job.path).toBe('Evanescence/Fallen/01 - Bring Me to Life.m4a');
    expect(existsSync(join(t.config.musicDir, job.path!))).toBe(true);
    const track = t.db.prepare('SELECT title, artist, album, year, track_no, available FROM tracks_view WHERE id = ?').get(job.trackId!);
    expect(track).toMatchObject({ title: 'Bring Me to Life', artist: 'Evanescence', album: 'Fallen', year: 2003, track_no: 1, available: 1 });
    // Ya no sale en el buscador, y en la página del artista apunta a la de la biblioteca.
    expect(await search('evanescence')).toEqual([]);
    const page = await call<{ artist: ExternalArtist; tracks: ExternalTrack[] }>(user.token, '/discover/artists/94');
    expect(page.tracks.find((x) => x.deezerId === 9401)!.trackId).toBe(job.trackId);
    // Volver a pedirla da la misma, sin descargar otra vez.
    const again = await call<DownloadJob>(admin.token, '/downloads', { method: 'POST', json: { deezerTrackId: 9401 } }, 202);
    expect(again.id).toBe(job.id);
  });

  it('dos clics seguidos: una sola descarga', { timeout: 20_000 }, async () => {
    const [a, b] = await Promise.all([start(9501), start(9501)]);
    expect(b.id).toBe(a.id);
    expect((await finished(a.id)).status).toBe('done');
    // Una sola descarga de la canción (los videoclips van aparte y después).
    expect(ytCalls().filter((c) => c.some((x) => x.includes('watch?v=')) && c[c.indexOf('-f') + 1]!.startsWith('bestaudio'))).toHaveLength(1);
  });

  it('si no hay ningún vídeo con la duración buena, falla con el motivo y se puede reintentar', { timeout: 20_000 }, async () => {
    const job = await finished((await start(9601)).id);
    expect(job.status).toBe('failed');
    expect(job.error).toMatch(/No he encontrado en YouTube «Self Esteem»/);
    const retry = await start(9601);
    expect(retry.id).not.toBe(job.id);
    await finished(retry.id);
  });

  it('si YouTube ha roto yt-dlp, lo actualiza y reintenta una vez', { timeout: 20_000 }, async () => {
    process.env.FAKE_YTDLP_BROKEN = '1';
    const job = await finished((await start(9602)).id);
    expect(job.status).toBe('done');
    expect(ytCalls().filter((c) => c[0] === '-U')).toHaveLength(1);
  });

  it('si sigue roto tras actualizar, falla con el motivo de YouTube (sin bucles)', { timeout: 20_000 }, async () => {
    process.env.FAKE_YTDLP_BROKEN = 'siempre';
    const music = tmpDir();
    const other = makeTestApp({ musicDir: music, deezerFetch: fakeDeezer().fetch, ytdlp: makeYtdlp({ bin: FAKE }) });
    const a = await other.createUser('admin');
    const res = await other.request('/api/v1/downloads', { method: 'POST', token: a.token, json: { deezerTrackId: 9401 } });
    const { id } = (await res.json()) as DownloadJob;
    let job: DownloadJob;
    do {
      await new Promise((r) => setTimeout(r, 25));
      job = (await (await other.request(`/api/v1/downloads/${id}`, { token: a.token })).json()) as DownloadJob;
    } while (job.status !== 'done' && job.status !== 'failed');
    expect(job.status).toBe('failed');
    expect(job.error).toMatch(/Sign in to confirm/);
    expect(ytCalls().filter((c) => c[0] === '-U')).toHaveLength(1);
  });

  it('con las descargas apagadas (YTDLP_BIN=off), 503', async () => {
    const off = makeTestApp({ deezerFetch: fakeDeezer().fetch });
    const a = await off.createUser('admin');
    expect((await off.request('/api/v1/downloads', { method: 'POST', token: a.token, json: { deezerTrackId: 9401 } })).status).toBe(503);
  });
});

describe('administrar las descargas', () => {
  it('lista qué se bajó, quién y de qué vídeo; solo para administradores', async () => {
    const { items } = await call<{ items: DownloadJob[] }>(admin.token, '/admin/downloads');
    const bring = items.find((x) => x.deezerTrackId === 9401)!;
    expect(bring).toMatchObject({ status: 'done', youtubeId: 'yt-bring-me-to-life', userName: expect.any(String) });
    await call(user.token, '/admin/downloads', {}, 403);
  });

  it('borrar quita el archivo y la canción vuelve a ser «de fuera»', { timeout: 20_000 }, async () => {
    const { items } = await call<{ items: DownloadJob[] }>(admin.token, '/admin/downloads');
    const bring = items.find((x) => x.deezerTrackId === 9401 && x.status === 'done')!;
    await call(user.token, `/admin/downloads/${bring.id}`, { method: 'DELETE' }, 403);
    await call(admin.token, `/admin/downloads/${bring.id}`, { method: 'DELETE' }, 204);
    expect(existsSync(join(t.config.musicDir, bring.path!))).toBe(false);
    expect(t.db.prepare('SELECT available FROM tracks WHERE id = ?').get(bring.trackId!)).toEqual({ available: 0 });
    expect((await search('evanescence')).map((x) => x.deezerId)).toEqual([9401]);
  });

  it('nunca borra un archivo que no creó OmniPlayer, ni fuera de la carpeta de música', { timeout: 20_000 }, async () => {
    const job = await finished((await start(9401)).id);
    const name = `fuera-${Date.now()}.m4a`;
    const outside = resolve(t.config.musicDir, '..', name); // junto a la carpeta de música, no dentro
    writeFileSync(outside, 'no tocar');
    t.db.prepare('UPDATE downloads SET path = ? WHERE id = ?').run(`../${name}`, job.id);
    await call(admin.token, `/admin/downloads/${job.id}`, { method: 'DELETE' }, 409);
    expect(readFileSync(outside, 'utf8')).toBe('no tocar');
    t.db.prepare('UPDATE downloads SET path = NULL WHERE id = ?').run(job.id);
    await call(admin.token, `/admin/downloads/${job.id}`, { method: 'DELETE' }, 409);
  });

  it('al arrancar, lo que estaba a medias queda como fallido', async () => {
    const { makeDownloader } = await import('../../server/downloads/queue.ts');
    t.db.prepare(
      `INSERT INTO downloads (id, deezer_track_id, title, artist, user_id, status, created_at) VALUES ('medias', 1, 'x', 'y', ?, 'downloading', 1)`,
    ).run(admin.id);
    mkdirSync(t.config.downloadsDir, { recursive: true });
    makeDownloader({ db: t.db, config: t.config, deezer: null, ytdlp: null });
    expect(t.db.prepare("SELECT status, error FROM downloads WHERE id = 'medias'").get()).toEqual({ status: 'failed', error: 'Se interrumpió al reiniciar el servidor.' });
  });
});
