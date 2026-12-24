import { execFileSync } from 'node:child_process';
import { existsSync, mkdtempSync, readdirSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { describe, expect, it } from 'vitest';
import { makeTestApp } from './helpers.ts';

const dir = mkdtempSync(join(tmpdir(), 'omni-profile-'));
const photo = (name: string, extra: string[] = []) => {
  const f = join(dir, name);
  execFileSync('ffmpeg', ['-v', 'error', '-y', '-f', 'lavfi', '-i', 'color=c=purple:s=900x600', '-frames:v', '1', ...extra, f]);
  return f;
};
const png = photo('a.png');
const jpg = photo('b.jpg');
const bytesOf = (f: string) => new Uint8Array(execFileSync('cat', [f]));

const setup = async (opts: Parameters<typeof makeTestApp>[0] = {}) => {
  const t = makeTestApp(opts);
  const me = await t.createUser();
  const auth = (token = me.token) => ({ authorization: `Bearer ${token}` });
  const put = (body: BodyInit, type = 'image/png', token = me.token) =>
    t.request('/api/v1/me/avatar', { method: 'PUT', body, headers: { ...auth(token), 'content-type': type } });
  const profile = async (res: Response) => ((await res.json()) as { profile: Record<string, unknown> }).profile;
  return { ...t, me, auth, put, profile };
};

describe('perfil propio', () => {
  it('mi perfil: nombre, correo, sin foto, contadores', async () => {
    const now = Date.now();
    const t = await setup({ now: () => now });
    const get = async () => t.profile(await t.request('/api/v1/me/profile', { token: t.me.token }));
    expect(await get()).toEqual({ id: t.me.id, name: 'u1', email: 'u1@test', avatarVersion: null, publicPlaylistCount: 0, playsThisMonth: 0 });
    const ins = t.db.prepare('INSERT INTO plays (user_id, track_id, started_at, ms_played, completed, client) VALUES (?, ?, ?, ?, 0, ?)');
    ins.run(t.me.id, 'a', now - 1000, 40_000, 'web');
    ins.run(t.me.id, 'b', now - 2000, 40_000, 'web');
    ins.run(t.me.id, 'c', now - 3000, 10_000, 'web');
    ins.run(t.me.id, 'd', now - 40 * 86_400_000, 40_000, 'web');
    expect((await get()).playsThisMonth).toBe(2);
  });

  it('cambiar el nombre', async () => {
    const t = await setup();
    const patch = (name: string) => t.request('/api/v1/me/profile', { method: 'PATCH', token: t.me.token, json: { name } });
    const res = await patch('  Lucía ');
    expect(res.status).toBe(200);
    expect((await t.profile(res)).name).toBe('Lucía');
    const me = (await (await t.request('/api/v1/auth/me', { token: t.me.token })).json()) as { user: { name: string } };
    expect(me.user.name).toBe('Lucía');
    expect((await patch('')).status).toBe(400);
    expect((await patch('x'.repeat(81))).status).toBe(400);
  });
});

describe('foto de perfil', () => {
  it('subir una foto la deja cuadrada de 512 px en DATA_DIR/avatars', async () => {
    const music = mkdtempSync(join(tmpdir(), 'omni-music-'));
    const t = await setup({ musicDir: music });
    const res = await t.put(bytesOf(png));
    expect(res.status).toBe(200);
    expect(typeof (await t.profile(res)).avatarVersion).toBe('number');
    const file = join(t.config.avatarDir, `${t.me.id}.jpg`);
    expect(existsSync(file)).toBe(true);
    const size = execFileSync('ffprobe', ['-v', 'error', '-show_entries', 'stream=width,height', '-of', 'csv=p=0', file]).toString().trim();
    expect(size).toBe('512,512');
    const get = await t.request(`/api/v1/users/${t.me.id}/avatar`, { token: t.me.token });
    expect(get.status).toBe(200);
    expect(get.headers.get('content-type')).toBe('image/jpeg');
    expect(get.headers.get('cache-control')).toContain('immutable');
    expect(readdirSync(music)).toEqual([]);
  });

  it('cambiar la foto sube la versión; quitarla borra el archivo', async () => {
    let now = 1_000_000;
    const t = await setup({ now: () => now });
    const v1 = (await t.profile(await t.put(bytesOf(png)))).avatarVersion as number;
    now += 5000;
    const v2 = (await t.profile(await t.put(bytesOf(jpg), 'image/jpeg'))).avatarVersion as number;
    expect(v2).toBeGreaterThan(v1);
    const del = await t.request('/api/v1/me/avatar', { method: 'DELETE', token: t.me.token });
    expect((await t.profile(del)).avatarVersion).toBeNull();
    expect(existsSync(join(t.config.avatarDir, `${t.me.id}.jpg`))).toBe(false);
    expect((await t.request(`/api/v1/users/${t.me.id}/avatar`, { token: t.me.token })).status).toBe(404);
  });

  it('lo que no es una foto se rechaza y la anterior se queda', async () => {
    const t = await setup();
    const before = (await t.profile(await t.put(bytesOf(png)))).avatarVersion;
    const enc = (s: string) => new TextEncoder().encode(s);
    const big = new Uint8Array(11 * 1024 * 1024);
    big.set([0xff, 0xd8, 0xff]);
    expect((await t.put(enc('%PDF-1.4\n1 0 obj'), 'image/jpeg')).status).toBe(400);
    expect((await t.put(enc('#EXTM3U\n#EXT-X-VERSION:3\nfile:///etc/passwd'), 'image/jpeg')).status).toBe(400);
    expect((await t.put(bytesOf(png), 'text/plain')).status).toBe(400);
    expect((await t.put(new Uint8Array([0xff, 0xd8, 0xff, 1, 2, 3]), 'image/jpeg')).status).toBe(400); // cabecera buena, imagen rota
    expect((await t.put(big, 'image/jpeg')).status).toBe(413);
    const after = await t.profile(await t.request('/api/v1/me/profile', { token: t.me.token }));
    expect(after.avatarVersion).toBe(before);
    expect(readdirSync(t.config.avatarDir)).toEqual([`${t.me.id}.jpg`]);
  });
});

describe('perfil de otra persona', () => {
  it('sin correo ni escuchas', async () => {
    const t = await setup();
    const other = await t.createUser();
    const res = await t.request(`/api/v1/users/${other.id}`, { token: t.me.token });
    expect(res.status).toBe(200);
    expect(Object.keys(await t.profile(res)).toSorted()).toEqual(['avatarVersion', 'id', 'name', 'playlists', 'publicPlaylistCount']);
  });

  it('una cuenta desactivada no existe', async () => {
    const t = await setup();
    const other = await t.createUser();
    await t.put(bytesOf(png), 'image/png', other.token);
    expect((await t.request(`/api/v1/users/${other.id}/avatar`, { token: t.me.token })).status).toBe(200);
    t.db.prepare('UPDATE users SET disabled = 1 WHERE id = ?').run(other.id);
    expect((await t.request(`/api/v1/users/${other.id}`, { token: t.me.token })).status).toBe(404);
    expect((await t.request(`/api/v1/users/${other.id}/avatar`, { token: t.me.token })).status).toBe(404);
    expect((await t.request('/api/v1/users/inventado', { token: t.me.token })).status).toBe(404);
    expect((await t.request(`/api/v1/users/${t.me.id}`)).status).toBe(401);
  });

  it('borrar la cuenta borra su foto', async () => {
    const t = await setup();
    const admin = await t.createUser('admin');
    const other = await t.createUser();
    await t.put(bytesOf(png), 'image/png', other.token);
    const file = join(t.config.avatarDir, `${other.id}.jpg`);
    expect(existsSync(file)).toBe(true);
    const res = await t.request(`/api/v1/admin/users/${other.id}`, { method: 'DELETE', token: admin.token });
    expect(res.status).toBe(204);
    expect(existsSync(file)).toBe(false);
  });
});
