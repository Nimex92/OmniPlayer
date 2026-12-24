import { beforeEach, describe, expect, it } from 'vitest';
import type { Playlist, SearchResult } from '../../src/api/types.ts';
import { makeTestApp } from './helpers.ts';

const setup = async () => {
  const t = makeTestApp();
  const alvaro = await t.createUser();
  const beatriz = await t.createUser();
  const rename = (id: string, name: string) => t.db.prepare('UPDATE users SET name = ? WHERE id = ?').run(name, id);
  rename(alvaro.id, 'Álvaro');
  rename(beatriz.id, 'Beatriz');
  const off = await t.createUser();
  rename(off.id, 'Desactivada');
  t.db.prepare('UPDATE users SET disabled = 1 WHERE id = ?').run(off.id);
  const make = async (token: string, name: string, isPublic: boolean) => {
    const res = await t.request('/api/v1/me/playlists', { token, method: 'POST', json: { name } });
    const p = ((await res.json()) as { playlist: Playlist }).playlist;
    if (isPublic) await t.request(`/api/v1/me/playlists/${p.id}`, { token, method: 'PATCH', json: { isPublic: true } });
    return p;
  };
  await make(alvaro.token, 'Ruta del Cantábrico', true);
  await make(beatriz.token, 'Ruta secreta', false);
  const search = async (token: string, q: string) => {
    const res = await t.request(`/api/v1/search?q=${encodeURIComponent(q)}`, { token });
    expect(res.status).toBe(200);
    return (await res.json()) as SearchResult;
  };
  return { ...t, alvaro, beatriz, search };
};

describe('buscar personas y listas', () => {
  let s: Awaited<ReturnType<typeof setup>>;
  beforeEach(async () => {
    s = await setup();
  });

  it('personas sin tildes ni mayúsculas', async () => {
    const r = await s.search(s.beatriz.token, 'alvaro');
    expect(r.people).toEqual([{ id: s.alvaro.id, name: 'Álvaro', avatarVersion: null }]);
    expect((await s.search(s.beatriz.token, 'BEA')).people.map((p) => p.name)).toEqual(['Beatriz']);
  });

  it('solo listas públicas', async () => {
    const r = await s.search(s.beatriz.token, 'ruta');
    expect(r.playlists.map((p) => p.name)).toEqual(['Ruta del Cantábrico']);
    expect(r.playlists[0]!.owner.name).toBe('Álvaro');
  });

  it('desactivados, ni ellos ni sus listas', async () => {
    expect((await s.search(s.beatriz.token, 'desact')).people).toEqual([]);
    s.db.prepare('UPDATE users SET disabled = 1 WHERE id = ?').run(s.alvaro.id);
    expect((await s.search(s.beatriz.token, 'ruta')).playlists).toEqual([]);
  });

  it('solo signos no rompe', async () => {
    const r = await s.search(s.beatriz.token, '!!');
    expect(Object.keys(r).toSorted()).toEqual(['albums', 'artists', 'people', 'playlists', 'tracks']);
    expect(await s.search(s.beatriz.token, '')).toEqual({ artists: [], albums: [], tracks: [], people: [], playlists: [] });
    expect(await s.search(s.beatriz.token, '   ')).toEqual({ artists: [], albums: [], tracks: [], people: [], playlists: [] });
  });
});
