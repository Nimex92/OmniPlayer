import { existsSync } from 'node:fs';
import { join, resolve } from 'node:path';
import { beforeAll, beforeEach, describe, expect, it } from 'vitest';
import type { DownloadJob, Track } from '../../src/api/types.ts';
import { makeYtdlp, youtubeIdFrom } from '../../server/downloads/ytdlp.ts';
import { audioHash } from '../../server/ffmpeg.ts';
import { fakeDeezer } from '../fixtures/fake-deezer.ts';
import { makeTestApp, tmpDir } from './helpers.ts';

const FAKE = resolve('tests/fixtures/fake-ytdlp.mjs');
let t: ReturnType<typeof makeTestApp>;
let admin: { id: string; token: string };
let user: { id: string; token: string };
let job: DownloadJob;

const call = async <T = unknown>(token: string, path: string, init: { method?: string; json?: unknown } = {}, status = 200): Promise<T> => {
  const res = await t.request(`/api/v1${path}`, { token, ...init });
  expect(res.status, `${init.method ?? 'GET'} ${path}: ${res.status === status ? '' : await res.clone().text()}`).toBe(status);
  return (res.status === 204 ? undefined : await res.json()) as T;
};
/** Espera a que la canción y su videoclip terminen. */
const settled = async (id: string): Promise<DownloadJob> => {
  for (let i = 0; i < 600; i++) {
    const j = await call<DownloadJob>(admin.token, `/downloads/${id}`);
    if (j.status === 'failed' || (j.status === 'done' && !['pending', 'searching'].includes(j.videoStatus ?? ''))) return j;
    await new Promise((r) => setTimeout(r, 25));
  }
  throw new Error('no termina');
};
const replace = (id: string, youtube: string, status = 202, token = admin.token) =>
  call<DownloadJob>(token, `/admin/downloads/${id}/replace`, { method: 'POST', json: { youtube } }, status);

beforeAll(async () => {
  const scratch = tmpDir();
  process.env.FAKE_YTDLP_LOG = join(scratch, 'log');
  process.env.FAKE_YTDLP_STATE = join(scratch, 'state');
  t = makeTestApp({ deezerFetch: fakeDeezer().fetch, ytdlp: makeYtdlp({ bin: FAKE }) });
  admin = await t.createUser('admin');
  user = await t.createUser();
  job = await settled((await call<DownloadJob>(admin.token, '/downloads', { method: 'POST', json: { deezerTrackId: 9401 } }, 202)).id);
}, 60_000);
beforeEach(() => {
  delete process.env.FAKE_YTDLP_BROKEN;
});

describe('sacar el vídeo de un enlace de YouTube', () => {
  it('acepta los enlaces de siempre y el id suelto', () => {
    expect(youtubeIdFrom('https://www.youtube.com/watch?v=xMLhJNkKEcg&list=RDxMLhJNkKEcg&start_radio=1')).toBe('xMLhJNkKEcg');
    expect(youtubeIdFrom('https://youtu.be/xMLhJNkKEcg?si=abc')).toBe('xMLhJNkKEcg');
    expect(youtubeIdFrom('https://music.youtube.com/watch?v=xMLhJNkKEcg')).toBe('xMLhJNkKEcg');
    expect(youtubeIdFrom('https://m.youtube.com/watch?feature=share&v=xMLhJNkKEcg')).toBe('xMLhJNkKEcg');
    expect(youtubeIdFrom('https://www.youtube.com/shorts/xMLhJNkKEcg')).toBe('xMLhJNkKEcg');
    expect(youtubeIdFrom('  xMLhJNkKEcg ')).toBe('xMLhJNkKEcg');
  });
  it('rechaza lo que no es de YouTube', () => {
    for (const bad of ['', 'hola', 'https://vimeo.com/123', 'https://evil.example/watch?v=xMLhJNkKEcg', 'https://www.youtube.com/watch?v=-rm -rf', '--exec=x']) {
      expect(youtubeIdFrom(bad), bad).toBeNull();
    }
  });
});

describe('cambiar una descarga por otro vídeo de YouTube', () => {
  it('cambia el audio en el mismo archivo, conserva etiquetas y carátula, y lleva escuchas, me gusta, listas y cola a la nueva', { timeout: 60_000 }, async () => {
    const old = job.trackId!;
    const abs = join(t.config.musicDir, job.path!);
    const before = await call<Track>(user.token, `/tracks/${old}`);
    // Lo que la familia ya tenía de la versión mala.
    t.db.prepare("INSERT INTO plays (user_id, track_id, started_at, ms_played, completed, client) VALUES (?, ?, 1, 1000, 1, 'web')").run(user.id, old);
    t.db.prepare('INSERT INTO likes (user_id, track_id, liked_at) VALUES (?, ?, 1)').run(user.id, old);
    t.db.prepare("INSERT INTO playlists (id, user_id, name, created_at, updated_at) VALUES ('lista1', ?, 'Mía', 1, 1)").run(user.id);
    t.db.prepare("INSERT INTO playlist_entries (playlist_id, track_id, position, added_at) VALUES ('lista1', ?, 0, 1)").run(old);
    t.db.prepare("INSERT INTO playback (user_id, track_ids, play_order, idx, position_ms, shuffle, repeat, updated_at) VALUES (?, ?, '[0]', 0, 0, 0, 'off', 1)").run(user.id, JSON.stringify([old]));

    const started = await replace(job.id, 'https://www.youtube.com/watch?v=yt-version-buena&list=RDx&start_radio=1');
    expect(started.status).toBe('downloading');
    const done = await settled(job.id);
    expect(done).toMatchObject({ status: 'done', error: null, youtubeId: 'yt-version-buena', path: job.path });
    const fresh = done.trackId!;
    expect(fresh).not.toBe(old);
    expect(await audioHash(abs)).toBe(fresh); // el archivo de siempre, con el audio nuevo

    const after = await call<Track>(user.token, `/tracks/${fresh}`);
    expect(after).toMatchObject({ title: before.title, artist: before.artist, album: before.album, trackNo: before.trackNo, hasCover: before.hasCover });
    const count = (sql: string, ...a: string[]) => (t.db.prepare(sql).get(...a) as { n: number }).n;
    expect(count('SELECT count(*) n FROM plays WHERE track_id = ?', fresh)).toBe(1);
    expect(count('SELECT count(*) n FROM likes WHERE track_id = ?', fresh)).toBe(1);
    expect(count('SELECT count(*) n FROM playlist_entries WHERE track_id = ?', fresh)).toBe(1);
    expect((t.db.prepare('SELECT track_ids FROM playback WHERE user_id = ?').get(user.id) as { track_ids: string }).track_ids).toBe(JSON.stringify([fresh]));
    expect(count('SELECT count(*) n FROM plays WHERE track_id = ?', old) + count('SELECT count(*) n FROM likes WHERE track_id = ?', old)).toBe(0);
    expect(t.db.prepare('SELECT available FROM tracks WHERE id = ?').get(old)).toEqual({ available: 0 });

    // El clip se busca de nuevo, y el primero que se prueba es ese mismo vídeo (suele tener imagen).
    expect(done.videoStatus).toBe('done');
    const v = t.db.prepare('SELECT youtube_id, offset_ms, path FROM videos WHERE track_id = ?').get(fresh) as { youtube_id: string; offset_ms: number; path: string };
    expect(v).toMatchObject({ youtube_id: 'yt-version-buena', offset_ms: 0 });
    expect(t.db.prepare('SELECT 1 FROM videos WHERE track_id = ?').get(old)).toBeUndefined();
    expect(existsSync(resolve(t.config.dataDir, `videos/${old}.mp4`))).toBe(false);
    job = done;
  });

  it('si YouTube falla, la canción se queda como estaba y dice por qué', { timeout: 30_000 }, async () => {
    const abs = join(t.config.musicDir, job.path!);
    const hash = await audioHash(abs);
    process.env.FAKE_YTDLP_BROKEN = 'siempre';
    await replace(job.id, 'https://youtu.be/yt-otra-cosa');
    const after = await settled(job.id);
    expect(after).toMatchObject({ status: 'done', youtubeId: 'yt-version-buena', trackId: job.trackId });
    expect(after.error).toMatch(/^No se ha podido cambiar/);
    expect(await audioHash(abs)).toBe(hash);
  });

  it('solo administradores, solo enlaces de YouTube, solo lo que bajó OmniPlayer', async () => {
    await replace(job.id, 'https://youtu.be/yt-otra-cosa', 403, user.token);
    await replace(job.id, 'https://vimeo.com/1', 400);
    await replace(job.id, 'https://youtu.be/yt-version-buena', 400); // ya es ese
    await replace('no-existe', 'https://youtu.be/yt-otra-cosa', 404);
    t.db.prepare('UPDATE downloads SET path = NULL WHERE id = ?').run(job.id);
    await replace(job.id, 'https://youtu.be/yt-otra-cosa', 409);
    t.db.prepare('UPDATE downloads SET path = ? WHERE id = ?').run(job.path, job.id);
  });
});

describe('cambiar o quitar solo el videoclip', () => {
  const setClip = (youtube: string, status = 202, token = admin.token) =>
    call<DownloadJob>(token, `/admin/downloads/${job.id}/video`, { method: 'POST', json: { youtube } }, status);
  const clipRow = () => t.db.prepare('SELECT youtube_id, offset_ms, path FROM videos WHERE track_id = ?').get(job.trackId!) as { youtube_id: string; offset_ms: number; path: string } | undefined;

  it('el clip que pegas se comprueba por el sonido y se sincroniza; el audio no se toca', { timeout: 30_000 }, async () => {
    // La canción suena ahora con «yt-version-buena»; su clip con 1,5 s de intro es «clip-version-buena».
    const hash = await audioHash(join(t.config.musicDir, job.path!));
    expect(['pending', 'searching']).toContain((await setClip('https://www.youtube.com/watch?v=clip-version-buena&list=RDx')).videoStatus);
    const after = await settled(job.id);
    expect(after).toMatchObject({ videoStatus: 'done', error: null, youtubeId: 'yt-version-buena', trackId: job.trackId });
    expect(clipRow()!.youtube_id).toBe('clip-version-buena');
    expect(Math.abs(clipRow()!.offset_ms - 1500)).toBeLessThanOrEqual(40);
    expect(await audioHash(join(t.config.musicDir, job.path!))).toBe(hash);
  });

  it('si no suena como la canción, no lo pone y se queda el de antes', { timeout: 30_000 }, async () => {
    await setClip('https://youtu.be/clip-otra-version-buena');
    const after = await settled(job.id);
    expect(after.videoStatus).toBe('done');
    expect(after.error).toMatch(/no suena como la canción/);
    expect(clipRow()!.youtube_id).toBe('clip-version-buena');
  });

  it('se puede quitar (sin clip bueno, mejor la portada)', async () => {
    const file = resolve(t.config.dataDir, clipRow()!.path);
    await call(admin.token, `/admin/downloads/${job.id}/video`, { method: 'DELETE' }, 204);
    expect(clipRow()).toBeUndefined();
    expect(existsSync(file)).toBe(false);
    expect((await call<DownloadJob>(admin.token, `/downloads/${job.id}`)).videoStatus).toBe('none');
    expect((await call<Track>(user.token, `/tracks/${job.trackId}`)).hasVideo).toBe(false);
  });

  it('solo administradores y solo enlaces de YouTube', async () => {
    await setClip('https://youtu.be/clip-version-buena', 403, user.token);
    await call(user.token, `/admin/downloads/${job.id}/video`, { method: 'DELETE' }, 403);
    await setClip('hola', 400);
    await call(admin.token, '/admin/downloads/no-existe/video', { method: 'POST', json: { youtube: 'https://youtu.be/clip-x' } }, 404);
  });
});

describe('una descarga fallida, con el enlace que tú digas', () => {
  it('se baja ese vídeo, se etiqueta con lo de Deezer, entra en la biblioteca y se quitan los intentos fallidos repetidos', { timeout: 60_000 }, async () => {
    const start = async () => settled((await call<DownloadJob>(admin.token, '/downloads', { method: 'POST', json: { deezerTrackId: 9601 } }, 202)).id);
    const first = await start();
    const second = await start();
    expect([first.status, second.status]).toEqual(['failed', 'failed']);

    const begun = await replace(second.id, 'https://www.youtube.com/watch?v=yt-self-esteem-a-mano&list=RDx&start_radio=1');
    expect(['queued', 'downloading']).toContain(begun.status);
    const done = await settled(second.id);
    expect(done).toMatchObject({ status: 'done', error: null, youtubeId: 'yt-self-esteem-a-mano' });
    expect(done.path).toMatch(/Self Esteem\.m4a$/);
    expect(existsSync(join(t.config.musicDir, done.path!))).toBe(true);
    expect((await call<Track>(user.token, `/tracks/${done.trackId}`)).title).toBe('Self Esteem');
    expect(done.videoStatus).toMatch(/done|none/); // y su videoclip se busca como siempre
    // El otro intento fallido de la misma canción ya no hace falta.
    await call(admin.token, `/downloads/${first.id}`, {}, 404);
  });

  it('una fallida sin enlace válido sigue fallida', async () => {
    const failed = await settled((await call<DownloadJob>(admin.token, '/downloads', { method: 'POST', json: { deezerTrackId: 9602 } }, 202)).id);
    if (failed.status !== 'failed') return; // si el falso encuentra esta, la prueba no aplica
    await replace(failed.id, 'no es un enlace', 400);
    expect((await call<DownloadJob>(admin.token, `/downloads/${failed.id}`)).status).toBe('failed');
  });
});
