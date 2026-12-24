import { existsSync, rmSync } from 'node:fs';
import { join, resolve } from 'node:path';
import { beforeAll, describe, expect, it } from 'vitest';
import type { DownloadJob, Track } from '../../src/api/types.ts';
import { makeYtdlp } from '../../server/downloads/ytdlp.ts';
import { CLIP_MIN_SCORE, makeDownloader } from '../../server/downloads/queue.ts';
import { makeDeezer } from '../../server/recs/deezer.ts';
import { fakeDeezer } from '../fixtures/fake-deezer.ts';
import { offsetAt } from '../../src/api/videoSync.ts';
import { makeTestApp } from './helpers.ts';

const FAKE = resolve('tests/fixtures/fake-ytdlp.mjs');
let t: ReturnType<typeof makeTestApp>;
let admin: { id: string; token: string };
let user: { id: string; token: string };
const jobs: Record<number, DownloadJob> = {};

const get = async <T>(path: string, token = admin.token): Promise<T> => (await (await t.request(`/api/v1${path}`, { token })).json()) as T;
const until = async (ok: () => Promise<boolean> | boolean, what: string) => {
  for (let i = 0; i < 600; i++) {
    if (await ok()) return;
    await new Promise((r) => setTimeout(r, 25));
  }
  throw new Error(`no llega: ${what}`);
};
const videoRow = (trackId: string) =>
  t.db.prepare('SELECT youtube_id, path, offset_ms, width, height, bytes FROM videos WHERE track_id = ?').get(trackId) as
    | { youtube_id: string; path: string; offset_ms: number; width: number; height: number; bytes: number }
    | undefined;
const start = async (id: number) => {
  const res = await t.request('/api/v1/downloads', { method: 'POST', token: admin.token, json: { deezerTrackId: id } });
  return (await res.json()) as DownloadJob;
};
const settled = (id: string) => until(async () => {
  const j = await get<DownloadJob>(`/downloads/${id}`);
  return j.status === 'failed' || (j.status === 'done' && ['done', 'none', 'failed'].includes(j.videoStatus ?? ''));
}, `descarga ${id}`);

beforeAll(async () => {
  delete process.env.FAKE_YTDLP_BROKEN;
  delete process.env.FAKE_YTDLP_LOG;
  t = makeTestApp({ deezerFetch: fakeDeezer().fetch, ytdlp: makeYtdlp({ bin: FAKE }) });
  admin = await t.createUser('admin');
  user = await t.createUser();
  // Dos a la vez: la segunda canción no espera a que se baje el clip de la primera.
  const [a, b] = [await start(9401), await start(9501)];
  await settled(a.id);
  await settled(b.id);
  jobs[9401] = await get<DownloadJob>(`/downloads/${a.id}`);
  jobs[9501] = await get<DownloadJob>(`/downloads/${b.id}`);
}, 60_000);

describe('videoclips', () => {
  it('el umbral deja fuera otras grabaciones de la misma canción (calibrado con clips reales)', () => {
    // Reales: clips buenos 0,69–1,00; el clip original de una canción versionada (otra grabación) dio 0,50.
    expect(CLIP_MIN_SCORE).toBeGreaterThan(0.5);
    expect(CLIP_MIN_SCORE).toBeLessThan(0.69);
  });

  it('tras descargar, busca el clip, descarta el de otra grabación por el sonido y guarda el bueno con su desfase', () => {
    const j = jobs[9401]!;
    expect(j.videoStatus).toBe('done');
    const v = videoRow(j.trackId!)!;
    expect(v.youtube_id).toBe('clip-bring-me-to-life'); // no «clip-otra-…», aunque salía antes
    expect(Math.abs(v.offset_ms - 1500)).toBeLessThanOrEqual(40);
    expect(v).toMatchObject({ width: 320, height: 180 });
    expect(v.bytes).toBeGreaterThan(0);
    // Fuera de la carpeta de música (Jellyfin no lo ve).
    expect(resolve(t.config.dataDir, v.path).startsWith(resolve(t.config.dataDir, 'videos'))).toBe(true);
    expect(existsSync(resolve(t.config.dataDir, v.path))).toBe(true);
  });

  it('la canción sale con hasVideo y el desfase, y el vídeo se sirve con Range', async () => {
    const track = await get<Track>(`/tracks/${jobs[9401]!.trackId}`, user.token);
    expect(track).toMatchObject({ hasVideo: true });
    expect(Math.abs(offsetAt(track.videoSync!, 0) - 1500)).toBeLessThanOrEqual(40);
    const full = await t.request(`/api/v1/tracks/${track.id}/video`, { token: user.token });
    expect(full.status).toBe(200);
    expect(full.headers.get('content-type')).toBe('video/mp4');
    const part = await t.request(`/api/v1/tracks/${track.id}/video`, { token: user.token, headers: { range: 'bytes=0-99' } });
    expect(part.status).toBe(206);
    expect((await part.arrayBuffer()).byteLength).toBe(100);
    expect((await t.request(`/api/v1/tracks/${track.id}/video`)).status).toBe(401);
  });

  it('una canción nueva no espera a los clips pendientes', () => {
    const clipAt = (t.db.prepare('SELECT created_at FROM videos WHERE track_id = ?').get(jobs[9401]!.trackId!) as { created_at: number }).created_at;
    expect(jobs[9501]!.finishedAt!).toBeLessThanOrEqual(clipAt);
  });

  it('sin clip que encaje, la canción se queda sin vídeo (y no pasa nada)', async () => {
    const j = await start(9402); // «Going Under» no tiene clip
    await settled(j.id);
    const done = await get<DownloadJob>(`/downloads/${j.id}`);
    expect(done.videoStatus).toBe('none');
    expect((await get<Track>(`/tracks/${done.trackId}`)).hasVideo).toBe(false);
    expect((await t.request(`/api/v1/tracks/${done.trackId}/video`, { token: admin.token })).status).toBe(404);
  }, 30_000);

  it('al arrancar, busca los clips que falten de lo ya descargado', async () => {
    const j = jobs[9501]!;
    const v = videoRow(j.trackId!)!;
    rmSync(resolve(t.config.dataDir, v.path));
    t.db.prepare('DELETE FROM videos WHERE track_id = ?').run(j.trackId!);
    t.db.prepare('UPDATE downloads SET video_status = NULL WHERE id = ?').run(j.id);
    const deezer = makeDeezer(t.db, { base: 'http://deezer.test', dir: t.config.deezerDir, fetch: fakeDeezer().fetch, delayMs: 0 });
    makeDownloader({ db: t.db, config: t.config, deezer, ytdlp: makeYtdlp({ bin: FAKE }) });
    await until(() => !!videoRow(j.trackId!), 'clip rellenado');
    expect(videoRow(j.trackId!)!.youtube_id).toBe('clip-last-resort');
  }, 30_000);

  it('borrar la descarga borra también su clip', async () => {
    const j = jobs[9401]!;
    const path = resolve(t.config.dataDir, videoRow(j.trackId!)!.path);
    expect((await t.request(`/api/v1/admin/downloads/${j.id}`, { method: 'DELETE', token: admin.token })).status).toBe(204);
    expect(existsSync(path)).toBe(false);
    expect(videoRow(j.trackId!)).toBeUndefined();
    expect(existsSync(join(t.config.musicDir, j.path!))).toBe(false);
  });
});
