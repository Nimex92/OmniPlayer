import { beforeEach, describe, expect, it } from 'vitest';
import type { Playlist, PlaylistDetail } from '../../src/api/types.ts';
import { scanLibrary } from '../../server/scanner/scan.ts';
import { makeAudio } from '../fixtures/make-audio.ts';
import { makeTestApp, tmpDir } from './helpers.ts';

const setup = async () => {
  const music = tmpDir();
  for (const [i, title] of ['Uno', 'Dos'].entries()) {
    makeAudio(music, `B/${i}.flac`, { freq: 440 + i * 41, seconds: 1, tags: { title, artist: 'Banda', album: 'Disco', track: String(i + 1) } });
  }
  const t = makeTestApp({ musicDir: music });
  await scanLibrary(t.db, t.config);
  const trackIds = (t.db.prepare('SELECT id FROM tracks ORDER BY title').all() as { id: string }[]).map((x) => x.id);
  const ana = await t.createUser();
  const beto = await t.createUser();
  const call = async <T = unknown>(token: string, path: string, init: { method?: string; json?: unknown } = {}, status = 200): Promise<T> => {
    const res = await t.request(`/api/v1${path}`, { token, ...init });
    expect(res.status, `${init.method ?? 'GET'} ${path}`).toBe(status);
    return (res.status === 204 ? undefined : await res.json()) as T;
  };
  const make = async (name = 'Ruta') => (await call<{ playlist: Playlist }>(ana.token, '/me/playlists', { method: 'POST', json: { name } }, 201)).playlist;
  const publish = (id: string, isPublic = true) =>
    call<{ playlist: Playlist }>(ana.token, `/me/playlists/${id}`, { method: 'PATCH', json: { isPublic } });
  const saved = async (token = beto.token) => (await call<{ items: Playlist[] }>(token, '/me/saved-playlists')).items;
  const savedRows = () => (t.db.prepare('SELECT count(*) AS n FROM saved_playlists').get() as { n: number }).n;
  return { ...t, ana, beto, trackIds, call, make, publish, saved, savedRows };
};

describe('listas públicas y guardadas', () => {
  let s: Awaited<ReturnType<typeof setup>>;
  beforeEach(async () => {
    s = await setup();
  });

  it('una lista nueva es privada y lleva su dueño', async () => {
    const p = await s.make();
    expect(p).toMatchObject({ isPublic: false, saved: false, owner: { id: s.ana.id, name: 'u1' } });
  });

  it('una lista privada ajena no existe', async () => {
    const p = await s.make();
    await s.call(s.beto.token, `/playlists/${p.id}`, {}, 404);
    await s.call(s.ana.token, `/playlists/${p.id}`, {}, 200);
  });

  it('hacerla pública: la ve y la guarda otro, y sale en su perfil', async () => {
    const p = await s.make();
    expect((await s.publish(p.id)).playlist.isPublic).toBe(true);
    const seen = await s.call<{ playlist: PlaylistDetail }>(s.beto.token, `/playlists/${p.id}`);
    expect(seen.playlist.entries).toEqual([]);
    expect(seen.playlist.saved).toBe(false);
    const profile = await s.call<{ profile: { publicPlaylistCount: number; playlists: Playlist[] } }>(s.beto.token, `/users/${s.ana.id}`);
    expect(profile.profile.publicPlaylistCount).toBe(1);
    expect(profile.profile.playlists.map((x) => x.id)).toEqual([p.id]);
    await s.call(s.beto.token, `/me/saved-playlists/${p.id}`, { method: 'PUT' }, 204);
    await s.call(s.beto.token, `/me/saved-playlists/${p.id}`, { method: 'PUT' }, 204);
    expect(s.savedRows()).toBe(1);
    expect(await s.saved()).toMatchObject([{ id: p.id, saved: true, owner: { name: 'u1' } }]);
    expect((await s.call<{ items: Playlist[] }>(s.beto.token, '/me/playlists')).items).toEqual([]);
    await s.call(s.beto.token, `/me/saved-playlists/${p.id}`, { method: 'DELETE' }, 204);
    expect(await s.saved()).toEqual([]);
  });

  it('siempre el contenido actual', async () => {
    const p = await s.make();
    await s.publish(p.id);
    await s.call(s.beto.token, `/me/saved-playlists/${p.id}`, { method: 'PUT' }, 204);
    expect((await s.saved())[0]!.trackCount).toBe(0);
    await s.call(s.ana.token, `/me/playlists/${p.id}/tracks`, { method: 'POST', json: { trackIds: [s.trackIds[0]] } });
    expect((await s.saved())[0]!.trackCount).toBe(1);
  });

  it('no puedo guardar la mía', async () => {
    const p = await s.make();
    await s.call(s.ana.token, `/me/saved-playlists/${p.id}`, { method: 'PUT' }, 400);
    await s.publish(p.id);
    await s.call(s.ana.token, `/me/saved-playlists/${p.id}`, { method: 'PUT' }, 400);
  });

  it('nadie más la cambia', async () => {
    const p = await s.make();
    await s.publish(p.id);
    const added = await s.call<{ playlist: PlaylistDetail }>(s.ana.token, `/me/playlists/${p.id}/tracks`, { method: 'POST', json: { trackIds: s.trackIds } });
    const [e1, e2] = added.playlist.entries.map((e) => e.id);
    const b = s.beto.token;
    await s.call(b, `/me/playlists/${p.id}`, { method: 'PATCH', json: { name: 'mía' } }, 404);
    await s.call(b, `/me/playlists/${p.id}`, { method: 'PATCH', json: { isPublic: false } }, 404);
    await s.call(b, `/me/playlists/${p.id}/tracks`, { method: 'POST', json: { trackIds: [s.trackIds[0]] } }, 404);
    await s.call(b, `/me/playlists/${p.id}/entries/${e1}`, { method: 'DELETE' }, 404);
    await s.call(b, `/me/playlists/${p.id}/order`, { method: 'PUT', json: { entryIds: [e2, e1] } }, 404);
    await s.call(b, `/me/playlists/${p.id}`, { method: 'DELETE' }, 404);
    const after = await s.call<{ playlist: PlaylistDetail }>(s.ana.token, `/playlists/${p.id}`);
    expect(after.playlist).toMatchObject({ name: 'Ruta', isPublic: true });
    expect(after.playlist.entries.map((e) => e.id)).toEqual([e1, e2]);
  });

  it('vuelve a privada: desaparece de las bibliotecas', async () => {
    const p = await s.make();
    await s.publish(p.id);
    await s.call(s.beto.token, `/me/saved-playlists/${p.id}`, { method: 'PUT' }, 204);
    await s.publish(p.id, false);
    expect(await s.saved()).toEqual([]);
    await s.call(s.beto.token, `/playlists/${p.id}`, {}, 404);
    expect(s.savedRows()).toBe(0);
    await s.publish(p.id);
    expect(await s.saved()).toEqual([]);
  });

  it('borrada: desaparece', async () => {
    const p = await s.make();
    await s.publish(p.id);
    await s.call(s.beto.token, `/me/saved-playlists/${p.id}`, { method: 'PUT' }, 204);
    await s.call(s.ana.token, `/me/playlists/${p.id}`, { method: 'DELETE' }, 204);
    expect(s.savedRows()).toBe(0);
    const q = await s.make('Otra');
    await s.publish(q.id);
    await s.call(s.beto.token, `/me/saved-playlists/${q.id}`, { method: 'PUT' }, 204);
    s.db.prepare('DELETE FROM users WHERE id = ?').run(s.beto.id);
    expect(s.savedRows()).toBe(0);
  });

  it('dueño desactivado: invisible', async () => {
    const p = await s.make();
    await s.publish(p.id);
    await s.call(s.beto.token, `/me/saved-playlists/${p.id}`, { method: 'PUT' }, 204);
    s.db.prepare('UPDATE users SET disabled = 1 WHERE id = ?').run(s.ana.id);
    expect(await s.saved()).toEqual([]);
    await s.call(s.beto.token, `/playlists/${p.id}`, {}, 404);
    await s.call(s.beto.token, `/me/saved-playlists/${p.id}`, { method: 'PUT' }, 404);
    s.db.prepare('UPDATE users SET disabled = 0 WHERE id = ?').run(s.ana.id);
    expect((await s.saved()).map((x) => x.id)).toEqual([p.id]);
  });

  it('PATCH vacío', async () => {
    const p = await s.make();
    await s.call(s.ana.token, `/me/playlists/${p.id}`, { method: 'PATCH', json: {} }, 400);
  });

  it('cambiar solo si es pública no toca updatedAt', async () => {
    const p = await s.make();
    const same = await s.publish(p.id);
    expect(same.playlist.updatedAt).toBe(p.updatedAt);
  });

  it('mi perfil cuenta mis listas públicas', async () => {
    const p = await s.make();
    await s.publish(p.id);
    await s.make('Privada');
    const me = await s.call<{ profile: { publicPlaylistCount: number } }>(s.ana.token, '/me/profile');
    expect(me.profile.publicPlaylistCount).toBe(1);
  });
});
