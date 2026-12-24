import { beforeAll, describe, expect, it } from 'vitest';
import type { Playback, Playlist, PlaylistDetail, Track } from '../../src/api/types.ts';
import { scanLibrary } from '../../server/scanner/scan.ts';
import { makeAudio } from '../fixtures/make-audio.ts';
import { makeTestApp, tmpDir } from './helpers.ts';

let t: ReturnType<typeof makeTestApp>;
let me: { id: string; token: string };
let other: { id: string; token: string };
const ids = {} as Record<'Uno' | 'Dos' | 'Tres' | 'Cuatro', string>;

const call = async <T = unknown>(token: string, path: string, init: { method?: string; json?: unknown } = {}, status = 200): Promise<T> => {
  const res = await t.request(`/api/v1${path}`, { token, ...init });
  expect(res.status, `${init.method ?? 'GET'} ${path}`).toBe(status);
  return (res.status === 204 ? undefined : await res.json()) as T;
};

beforeAll(async () => {
  const music = tmpDir();
  let f = 400;
  for (const [i, title] of ['Uno', 'Dos', 'Tres', 'Cuatro'].entries()) {
    makeAudio(music, `B/${i}.flac`, { freq: (f += 41), seconds: 1, tags: { title, artist: 'Banda', album: 'Disco', track: String(i + 1) }, cover: true });
  }
  t = makeTestApp({ musicDir: music });
  await scanLibrary(t.db, t.config);
  for (const r of t.db.prepare('SELECT id, title FROM tracks').all() as { id: string; title: string }[]) ids[r.title as keyof typeof ids] = r.id;
  me = await t.createUser();
  other = await t.createUser();
});

describe('me gusta', () => {
  it('marcar, listar (lo último primero) y quitar; cada cual los suyos', async () => {
    await call(me.token, `/me/likes/${ids.Dos}`, { method: 'PUT' }, 204);
    await call(me.token, `/me/likes/${ids.Uno}`, { method: 'PUT' }, 204);
    await call(me.token, `/me/likes/${ids.Uno}`, { method: 'PUT' }, 204); // dos veces no duplica
    expect((await call<{ trackIds: string[] }>(me.token, '/me/likes')).trackIds.toSorted()).toEqual([ids.Uno, ids.Dos].toSorted());
    const { tracks } = await call<{ tracks: Track[] }>(me.token, '/me/likes/tracks');
    expect(tracks.map((x) => x.title)).toEqual(['Uno', 'Dos']);
    expect((await call<{ trackIds: string[] }>(other.token, '/me/likes')).trackIds).toEqual([]);
    await call(me.token, `/me/likes/${ids.Dos}`, { method: 'DELETE' }, 204);
    expect((await call<{ tracks: Track[] }>(me.token, '/me/likes/tracks')).tracks.map((x) => x.title)).toEqual(['Uno']);
  });

  it('una canción que no existe da 404 y sin sesión 401', async () => {
    await call(me.token, '/me/likes/0123456789abcdef0123456789abcdef', { method: 'PUT' }, 404);
    expect((await t.request('/api/v1/me/likes')).status).toBe(401);
  });

  it('una canción no disponible no sale, pero el me gusta se conserva', async () => {
    t.db.prepare('UPDATE tracks SET available = 0 WHERE id = ?').run(ids.Uno);
    expect((await call<{ tracks: Track[] }>(me.token, '/me/likes/tracks')).tracks).toEqual([]);
    t.db.prepare('UPDATE tracks SET available = 1 WHERE id = ?').run(ids.Uno);
    expect((await call<{ tracks: Track[] }>(me.token, '/me/likes/tracks')).tracks.map((x) => x.title)).toEqual(['Uno']);
  });
});

describe('listas', () => {
  let list: Playlist;

  it('crear y ver mis listas, con contadores y portadas', async () => {
    list = (await call<{ playlist: Playlist }>(me.token, '/me/playlists', { method: 'POST', json: { name: '  Para correr ' } }, 201)).playlist;
    expect(list).toMatchObject({ name: 'Para correr', isPublic: false, saved: false, trackCount: 0, durationMs: 0, coverTrackIds: [] });
    await call(me.token, '/me/playlists', { method: 'POST', json: { name: '' } }, 400);
    expect((await call<{ items: Playlist[] }>(me.token, '/me/playlists')).items.map((p) => p.name)).toEqual(['Para correr']);
    expect((await call<{ items: Playlist[] }>(other.token, '/me/playlists')).items).toEqual([]);
  });

  it('añadir canciones al final (se pueden repetir) y verlas en orden', async () => {
    await call(me.token, `/me/playlists/${list.id}/tracks`, { method: 'POST', json: { trackIds: [ids.Tres, ids.Uno] } });
    const r = await call<{ playlist: PlaylistDetail }>(me.token, `/me/playlists/${list.id}/tracks`, { method: 'POST', json: { trackIds: [ids.Tres] } });
    expect(r.playlist.entries.map((e) => e.track.title)).toEqual(['Tres', 'Uno', 'Tres']);
    expect(r.playlist.trackCount).toBe(3);
    await call(me.token, `/me/playlists/${list.id}/tracks`, { method: 'POST', json: { trackIds: ['no-existe'] } }, 404);
    await call(me.token, `/me/playlists/${list.id}/tracks`, { method: 'POST', json: { trackIds: [] } }, 400);
  });

  it('reordenar y quitar entradas', async () => {
    const { playlist } = await call<{ playlist: PlaylistDetail }>(me.token, `/me/playlists/${list.id}`);
    const [a, b, c] = playlist.entries.map((e) => e.id);
    const re = await call<{ playlist: PlaylistDetail }>(me.token, `/me/playlists/${list.id}/order`, { method: 'PUT', json: { entryIds: [c, a, b] } });
    expect(re.playlist.entries.map((e) => e.id)).toEqual([c, a, b]);
    await call(me.token, `/me/playlists/${list.id}/order`, { method: 'PUT', json: { entryIds: [a, b] } }, 400); // tiene que estar entera
    const del = await call<{ playlist: PlaylistDetail }>(me.token, `/me/playlists/${list.id}/entries/${a}`, { method: 'DELETE' });
    expect(del.playlist.entries.map((e) => e.id)).toEqual([c, b]);
    expect(del.playlist.coverTrackIds).toEqual([ids.Tres, ids.Uno]);
  });

  it('renombrar y borrar; nadie más puede verla ni tocarla', async () => {
    await call(other.token, `/me/playlists/${list.id}`, {}, 404);
    await call(other.token, `/me/playlists/${list.id}`, { method: 'PATCH', json: { name: 'Mía' } }, 404);
    await call(other.token, `/me/playlists/${list.id}/tracks`, { method: 'POST', json: { trackIds: [ids.Uno] } }, 404);
    await call(other.token, `/me/playlists/${list.id}`, { method: 'DELETE' }, 404);
    const r = await call<{ playlist: Playlist }>(me.token, `/me/playlists/${list.id}`, { method: 'PATCH', json: { name: 'Para andar' } });
    expect(r.playlist.name).toBe('Para andar');
    await call(me.token, `/me/playlists/${list.id}`, { method: 'DELETE' }, 204);
    expect((await call<{ items: Playlist[] }>(me.token, '/me/playlists')).items).toEqual([]);
  });
});

describe('seguir por donde iba', () => {
  it('sin nada guardado devuelve null', async () => {
    expect((await call<{ playback: Playback | null }>(other.token, '/me/playback')).playback).toBeNull();
  });

  it('guarda la cola y la recupera con las canciones completas', async () => {
    const state = { trackIds: [ids.Uno, ids.Dos, ids.Tres], order: [2, 0, 1], index: 1, positionMs: 42_500, shuffle: true, repeat: 'all', device: 'Firefox en Linux' };
    await call(me.token, '/me/playback', { method: 'PUT', json: state }, 204);
    const { playback } = await call<{ playback: Playback }>(me.token, '/me/playback');
    expect(playback.tracks.map((x) => x.title)).toEqual(['Uno', 'Dos', 'Tres']);
    expect(playback).toMatchObject({ order: [2, 0, 1], index: 1, positionMs: 42_500, shuffle: true, repeat: 'all', device: 'Firefox en Linux' });
    expect(typeof playback.updatedAt).toBe('number');
    expect((await call<{ playback: Playback | null }>(other.token, '/me/playback')).playback).toBeNull();
  });

  it('rechaza estados incoherentes', async () => {
    const ok = { trackIds: [ids.Uno, ids.Dos], order: [0, 1], index: 0, positionMs: 0, shuffle: false, repeat: 'off' };
    await call(me.token, '/me/playback', { method: 'PUT', json: { ...ok, order: [0, 0] } }, 400);
    await call(me.token, '/me/playback', { method: 'PUT', json: { ...ok, index: 2 } }, 400);
    await call(me.token, '/me/playback', { method: 'PUT', json: { ...ok, repeat: 'siempre' } }, 400);
    await call(me.token, '/me/playback', { method: 'PUT', json: { ...ok, trackIds: Array(1001).fill(ids.Uno), order: [...Array(1001).keys()] } }, 400);
  });

  it('si una canción ya no está, se quita de la cola sin perder la que sonaba', async () => {
    await call(me.token, '/me/playback', { method: 'PUT', json: { trackIds: [ids.Uno, ids.Dos, ids.Tres], order: [0, 1, 2], index: 2, positionMs: 1000, shuffle: false, repeat: 'off' } }, 204);
    t.db.prepare('UPDATE tracks SET available = 0 WHERE id = ?').run(ids.Uno);
    const { playback } = await call<{ playback: Playback }>(me.token, '/me/playback');
    expect(playback.tracks.map((x) => x.title)).toEqual(['Dos', 'Tres']);
    expect(playback.order).toEqual([0, 1]);
    expect(playback.tracks[playback.order[playback.index]!]!.title).toBe('Tres');
    t.db.prepare('UPDATE tracks SET available = 1 WHERE id = ?').run(ids.Uno);
  });

  it('si ya no queda la que sonaba, empieza en la siguiente desde el principio', async () => {
    await call(me.token, '/me/playback', { method: 'PUT', json: { trackIds: [ids.Uno, ids.Dos, ids.Tres], order: [0, 1, 2], index: 1, positionMs: 9000, shuffle: false, repeat: 'off' } }, 204);
    t.db.prepare('UPDATE tracks SET available = 0 WHERE id = ?').run(ids.Dos);
    const { playback } = await call<{ playback: Playback }>(me.token, '/me/playback');
    expect(playback.tracks[playback.order[playback.index]!]!.title).toBe('Tres');
    expect(playback.positionMs).toBe(0);
    t.db.prepare('UPDATE tracks SET available = 1 WHERE id = ?').run(ids.Dos);
  });
});

describe('al borrar la cuenta', () => {
  it('se borran sus me gusta, listas y cola', async () => {
    const u = await t.createUser();
    await call(u.token, `/me/likes/${ids.Uno}`, { method: 'PUT' }, 204);
    await call(u.token, '/me/playlists', { method: 'POST', json: { name: 'X' } }, 201);
    await call(u.token, '/me/playback', { method: 'PUT', json: { trackIds: [ids.Uno], order: [0], index: 0, positionMs: 0, shuffle: false, repeat: 'off' } }, 204);
    t.db.prepare('DELETE FROM users WHERE id = ?').run(u.id);
    for (const table of ['likes', 'playlists', 'playback']) {
      expect((t.db.prepare(`SELECT COUNT(*) AS n FROM ${table} WHERE user_id = ?`).get(u.id) as { n: number }).n, table).toBe(0);
    }
  });
});
