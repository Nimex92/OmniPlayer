import { beforeAll, describe, expect, it } from 'vitest';
import { scanLibrary } from '../../server/scanner/scan.ts';
import { makeAudio } from '../fixtures/make-audio.ts';
import { makeTestApp, tmpDir } from './helpers.ts';

let t: ReturnType<typeof makeTestApp>;
let trackId: string;

beforeAll(async () => {
  const music = tmpDir();
  makeAudio(music, 'A/a.flac', { seconds: 1, tags: { title: 'A', artist: 'A' } });
  t = makeTestApp({ musicDir: music });
  await scanLibrary(t.db, t.config);
  trackId = (t.db.prepare('SELECT id FROM tracks').get() as { id: string }).id;
});

describe('escuchas', () => {
  it('se crea y se actualiza', async () => {
    const u = await t.createUser();
    const res = await t.request('/api/v1/plays', { method: 'POST', token: u.token, json: { trackId, startedAt: 1_700_000_000_000, client: 'web' } });
    expect(res.status).toBe(200);
    const { id } = (await res.json()) as { id: number };
    const patch = await t.request(`/api/v1/plays/${id}`, { method: 'PATCH', token: u.token, json: { msPlayed: 61_000, completed: true } });
    expect(patch.status).toBe(204);
    expect(t.db.prepare('SELECT user_id, track_id, started_at, ms_played, completed, client FROM plays WHERE id = ?').get(id)).toEqual({
      user_id: u.id, track_id: trackId, started_at: 1_700_000_000_000, ms_played: 61_000, completed: 1, client: 'web',
    });
  });

  it('otro usuario no puede actualizarla', async () => {
    const a = await t.createUser();
    const b = await t.createUser();
    const { id } = (await (await t.request('/api/v1/plays', { method: 'POST', token: a.token, json: { trackId, startedAt: Date.now(), client: 'web' } })).json()) as { id: number };
    expect((await t.request(`/api/v1/plays/${id}`, { method: 'PATCH', token: b.token, json: { msPlayed: 1, completed: false } })).status).toBe(404);
  });

  it('pista inexistente da 404', async () => {
    const u = await t.createUser();
    expect((await t.request('/api/v1/plays', { method: 'POST', token: u.token, json: { trackId: 'f'.repeat(32), startedAt: Date.now(), client: 'web' } })).status).toBe(404);
  });

  it('valores inválidos dan 400', async () => {
    const u = await t.createUser();
    const { id } = (await (await t.request('/api/v1/plays', { method: 'POST', token: u.token, json: { trackId, startedAt: Date.now(), client: 'web' } })).json()) as { id: number };
    expect((await t.request(`/api/v1/plays/${id}`, { method: 'PATCH', token: u.token, json: { msPlayed: -5, completed: false } })).status).toBe(400);
    expect((await t.request('/api/v1/plays', { method: 'POST', token: u.token, json: { trackId, startedAt: 'ayer', client: 'web' } })).status).toBe(400);
  });

  it('sin sesión da 401', async () => {
    expect((await t.request('/api/v1/plays', { method: 'POST', json: { trackId, startedAt: Date.now(), client: 'web' } })).status).toBe(401);
  });
});
