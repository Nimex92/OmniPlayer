import { beforeAll, describe, expect, it } from 'vitest';
import { copyFileSync, mkdirSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';
import { scanLibrary } from '../../server/scanner/scan.ts';
import { makeAudio } from '../fixtures/make-audio.ts';
import { makeTestApp, tmpDir } from './helpers.ts';

let t: ReturnType<typeof makeTestApp>;
let admin: { id: string; token: string };

beforeAll(async () => {
  const music = tmpDir();
  makeAudio(music, 'A/a.flac', { seconds: 1, tags: { title: 'A', artist: 'A', album: 'X' } });
  const dup = makeAudio(music, 'A/b.flac', { seconds: 1, freq: 600, tags: { title: 'B', artist: 'A', album: 'X' } });
  mkdirSync(join(music, 'copias'));
  copyFileSync(dup, join(music, 'copias/b.flac'));
  makeAudio(music, 'Piter G/sin.mp3', { format: 'mp3', seconds: 1, freq: 700 });
  writeFileSync(join(music, 'roto.flac'), 'no es audio');
  t = makeTestApp({ musicDir: music });
  admin = await t.createUser('admin', 'nimex@test');
});

const asAdmin = (path: string, init: Parameters<typeof t.request>[1] = {}) => t.request(path, { ...init, token: admin.token });

describe('administración', () => {
  it('un usuario normal recibe 403 en todas las rutas', async () => {
    const u = await t.createUser();
    for (const [method, path] of [
      ['GET', '/api/v1/admin/users'], ['POST', '/api/v1/admin/invites'], ['DELETE', '/api/v1/admin/invites/x'],
      ['PATCH', '/api/v1/admin/users/x'], ['DELETE', '/api/v1/admin/users/x'], ['GET', '/api/v1/admin/library'],
      ['POST', '/api/v1/admin/library/scan'], ['GET', '/api/v1/admin/library/problems'],
    ] as const) {
      const res = await t.request(path, { method, token: u.token, json: method === 'GET' || method === 'DELETE' ? undefined : {} });
      expect(res.status, `${method} ${path}`).toBe(403);
    }
  });

  it('invitar devuelve el enlace, aparece en la lista y sirve para crear la cuenta', async () => {
    const res = await asAdmin('/api/v1/admin/invites', { method: 'POST', json: { email: 'Familia@Test', role: 'user' } });
    expect(res.status).toBe(200);
    const { url } = (await res.json()) as { url: string };
    expect(url).toMatch(/^https:\/\/musica\.test\/invitacion\/[\w-]{20,}$/);
    const list = (await (await asAdmin('/api/v1/admin/users')).json()) as { invites: { id: string; email: string; role: string }[] };
    expect(list.invites.map((i) => i.email)).toContain('familia@test');
    const token = url.split('/').pop()!;
    expect((await t.request(`/api/v1/auth/invite/${token}`, { method: 'POST', json: { name: 'Familia', password: 'clave-larga-1' } })).status).toBe(200);
  });

  it('reinvitar sustituye la invitación anterior y se puede borrar', async () => {
    const first = (await (await asAdmin('/api/v1/admin/invites', { method: 'POST', json: { email: 'otro@test', role: 'user' } })).json()) as { url: string };
    await asAdmin('/api/v1/admin/invites', { method: 'POST', json: { email: 'otro@test', role: 'admin' } });
    expect((await t.request(`/api/v1/auth/invite/${first.url.split('/').pop()}`)).status).toBe(404);
    const list = (await (await asAdmin('/api/v1/admin/users')).json()) as { invites: { id: string; email: string; role: string }[] };
    const inv = list.invites.filter((i) => i.email === 'otro@test');
    expect(inv).toHaveLength(1);
    expect(inv[0]!.role).toBe('admin');
    expect((await asAdmin(`/api/v1/admin/invites/${inv[0]!.id}`, { method: 'DELETE' })).status).toBe(204);
  });

  it('invitar a un correo que ya tiene cuenta da 409', async () => {
    const res = await asAdmin('/api/v1/admin/invites', { method: 'POST', json: { email: 'nimex@test', role: 'user' } });
    expect(res.status).toBe(409);
  });

  it('la lista de usuarios no expone contraseñas', async () => {
    const { users } = (await (await asAdmin('/api/v1/admin/users')).json()) as { users: Record<string, unknown>[] };
    expect(users.length).toBeGreaterThan(0);
    for (const u of users) expect(Object.keys(u).toSorted()).toEqual(['avatarVersion', 'createdAt', 'disabled', 'email', 'id', 'lastLoginAt', 'name', 'role']);
  });

  it('desactivar cierra sus sesiones; reactivar le deja entrar otra vez', async () => {
    const u = await t.createUser();
    expect((await asAdmin(`/api/v1/admin/users/${u.id}`, { method: 'PATCH', json: { disabled: true } })).status).toBe(200);
    expect((await t.request('/api/v1/auth/me', { token: u.token })).status).toBe(401);
    expect(t.db.prepare('SELECT COUNT(*) AS n FROM sessions WHERE user_id = ?').get(u.id)).toEqual({ n: 0 });
    await asAdmin(`/api/v1/admin/users/${u.id}`, { method: 'PATCH', json: { disabled: false } });
    expect(await t.login(u.email)).toBeTruthy();
  });

  it('cambiar el rol', async () => {
    const u = await t.createUser();
    const res = await asAdmin(`/api/v1/admin/users/${u.id}`, { method: 'PATCH', json: { role: 'admin' } });
    expect(((await res.json()) as { user: { role: string } }).user.role).toBe('admin');
  });

  it('nunca se queda sin administradores activos', async () => {
    const t2 = makeTestApp();
    const only = await t2.createUser('admin');
    for (const json of [{ role: 'user' }, { disabled: true }]) {
      const res = await t2.request(`/api/v1/admin/users/${only.id}`, { method: 'PATCH', token: only.token, json });
      expect(res.status).toBe(409);
      expect(await res.json()).toEqual({ error: 'Tiene que quedar al menos un administrador.' });
    }
    expect((await t2.request(`/api/v1/admin/users/${only.id}`, { method: 'DELETE', token: only.token })).status).toBe(409);
  });

  it('borrar un usuario conserva sus escuchas', async () => {
    const u = await t.createUser();
    t.db.prepare("INSERT INTO plays (user_id, track_id, started_at, client) VALUES (?, 'x', 0, 'web')").run(u.id);
    expect((await asAdmin(`/api/v1/admin/users/${u.id}`, { method: 'DELETE' })).status).toBe(204);
    expect(t.db.prepare("SELECT user_id FROM plays WHERE track_id = 'x'").get()).toEqual({ user_id: null });
    expect((await asAdmin('/api/v1/admin/users/nadie', { method: 'DELETE' })).status).toBe(404);
  });

  it('escanear actualiza el estado de la biblioteca', async () => {
    const before = (await (await asAdmin('/api/v1/admin/library')).json()) as { lastScan: unknown };
    expect(before.lastScan).toBeNull();
    expect((await asAdmin('/api/v1/admin/library/scan', { method: 'POST' })).status).toBe(202);
    await scanLibrary(t.db, t.config); // espera a la misma pasada
    const after = (await (await asAdmin('/api/v1/admin/library')).json()) as { tracks: number; artists: number; albums: number; bytes: number; lastScan: { added: number; at: number }; scanning: boolean };
    expect(after).toMatchObject({ tracks: 3, artists: 2, albums: 2, scanning: false });
    expect(after.bytes).toBeGreaterThan(0);
    expect(after.lastScan.added).toBe(3);
    expect(after.lastScan.at).toBeGreaterThan(0);
  });

  it('lista los problemas: sin etiquetas, ilegibles y duplicados', async () => {
    await scanLibrary(t.db, t.config);
    const { items } = (await (await asAdmin('/api/v1/admin/library/problems')).json()) as { items: { path: string; problem: string }[] };
    expect(items).toEqual(
      expect.arrayContaining([
        { path: 'Piter G/sin.mp3', problem: 'sin etiquetas' },
        { path: 'roto.flac', problem: 'no se puede leer' },
        { path: 'A/b.flac', problem: 'duplicado' },
        { path: 'copias/b.flac', problem: 'duplicado' },
      ]),
    );
    expect(items).toHaveLength(4);
  });
});
