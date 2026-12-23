import { describe, expect, it } from 'vitest';
import { bootstrapAdmin } from '../../server/auth.ts';
import { randomToken, sha256 } from '../../server/security.ts';
import { makeTestApp, PASSWORD } from './helpers.ts';

const DAY = 86_400_000;

function addInvite(db: ReturnType<typeof makeTestApp>['db'], email: string, expiresAt = Date.now() + 7 * DAY) {
  const token = randomToken();
  db.prepare('INSERT INTO invites (token_hash, email, role, created_at, expires_at) VALUES (?, ?, ?, ?, ?)').run(sha256(token), email, 'user', Date.now(), expiresAt);
  return token;
}

describe('cuentas', () => {
  it('login correcto devuelve token y cookie', async () => {
    const t = makeTestApp();
    const u = await t.createUser('user', 'ana@test');
    const res = await t.request('/api/v1/auth/login', { method: 'POST', json: { email: 'ANA@test', password: PASSWORD } });
    expect(res.status).toBe(200);
    const body = (await res.json()) as { token: string; user: { email: string; role: string } };
    expect(body.token).toBeTruthy();
    expect(body.user).toMatchObject({ id: u.id, email: 'ana@test', role: 'user' });
    const cookie = res.headers.get('set-cookie') ?? '';
    expect(cookie).toContain('op_session=');
    expect(cookie).toContain('HttpOnly');
    expect(cookie).toContain('Secure');
    expect(cookie).toContain('SameSite=Lax');
  });

  it('login incorrecto da el mismo error con correo inexistente', async () => {
    const t = makeTestApp();
    await t.createUser('user', 'ana@test');
    for (const email of ['ana@test', 'nadie@test']) {
      const res = await t.request('/api/v1/auth/login', { method: 'POST', json: { email, password: 'mala-clave-1' } });
      expect(res.status).toBe(401);
      expect(await res.json()).toEqual({ error: 'Correo o contraseña incorrectos.' });
    }
  });

  it('Bearer y cookie dan acceso a /auth/me', async () => {
    const t = makeTestApp();
    const u = await t.createUser();
    const bearer = await t.request('/api/v1/auth/me', { token: u.token });
    expect(bearer.status).toBe(200);
    const cookie = await t.request('/api/v1/auth/me', { headers: { cookie: `op_session=${u.token}` } });
    expect(cookie.status).toBe(200);
    expect(((await cookie.json()) as { user: { id: string } }).user.id).toBe(u.id);
  });

  it('sin sesión da 401', async () => {
    const t = makeTestApp();
    expect((await t.request('/api/v1/auth/me')).status).toBe(401);
    expect((await t.request('/api/v1/auth/me', { token: 'inventado' })).status).toBe(401);
  });

  it('usuario desactivado con sesión abierta pierde el acceso', async () => {
    const t = makeTestApp();
    const u = await t.createUser();
    t.db.prepare('UPDATE users SET disabled = 1 WHERE id = ?').run(u.id);
    expect((await t.request('/api/v1/auth/me', { token: u.token })).status).toBe(401);
  });

  it('logout cierra la sesión', async () => {
    const t = makeTestApp();
    const u = await t.createUser();
    expect((await t.request('/api/v1/auth/logout', { method: 'POST', token: u.token })).status).toBe(200);
    expect((await t.request('/api/v1/auth/me', { token: u.token })).status).toBe(401);
  });

  it('invitación: se consulta, crea la cuenta y no se puede reutilizar', async () => {
    const t = makeTestApp();
    const token = addInvite(t.db, 'familia@test');
    const info = await t.request(`/api/v1/auth/invite/${token}`);
    expect(await info.json()).toEqual({ email: 'familia@test', role: 'user' });
    const res = await t.request(`/api/v1/auth/invite/${token}`, { method: 'POST', json: { name: 'Familia', password: 'clave-larga-1' } });
    expect(res.status).toBe(200);
    const { token: session } = (await res.json()) as { token: string };
    expect((await t.request('/api/v1/auth/me', { token: session })).status).toBe(200);
    expect(await t.login('familia@test', 'clave-larga-1')).toBeTruthy();
    const again = await t.request(`/api/v1/auth/invite/${token}`, { method: 'POST', json: { name: 'Otra', password: 'clave-larga-1' } });
    expect(again.status).toBe(404);
    expect(await again.json()).toEqual({ error: 'La invitación no existe o ha caducado.' });
  });

  it('contraseña demasiado corta se rechaza', async () => {
    const t = makeTestApp();
    const token = addInvite(t.db, 'familia@test');
    const res = await t.request(`/api/v1/auth/invite/${token}`, { method: 'POST', json: { name: 'F', password: 'corta' } });
    expect(res.status).toBe(400);
  });

  it('invitación caducada da 404', async () => {
    let clock = Date.now();
    const t = makeTestApp({ now: () => clock });
    const token = addInvite(t.db, 'familia@test', clock + 7 * DAY);
    clock += 8 * DAY;
    expect((await t.request(`/api/v1/auth/invite/${token}`)).status).toBe(404);
  });

  it('la sesión caduca a los 90 días sin uso', async () => {
    let clock = Date.now();
    const t = makeTestApp({ now: () => clock });
    const u = await t.createUser();
    clock += 91 * DAY;
    expect((await t.request('/api/v1/auth/me', { token: u.token })).status).toBe(401);
  });

  it('el 11º intento fallido da 429', async () => {
    const t = makeTestApp();
    await t.createUser('user', 'ana@test');
    for (let i = 0; i < 10; i++) {
      const r = await t.request('/api/v1/auth/login', { method: 'POST', json: { email: 'ana@test', password: 'mala-clave-1' } });
      expect(r.status).toBe(401);
    }
    const res = await t.request('/api/v1/auth/login', { method: 'POST', json: { email: 'ana@test', password: PASSWORD } });
    expect(res.status).toBe(429);
    expect(await res.json()).toEqual({ error: 'Demasiados intentos. Espera unos minutos.' });
  });

  it('20 intentos fallidos a la vez no se saltan el límite', async () => {
    const t = makeTestApp();
    await t.createUser('user', 'ana@test');
    const all = await Promise.all(
      Array.from({ length: 20 }, () => t.request('/api/v1/auth/login', { method: 'POST', json: { email: 'ana@test', password: 'mala-clave-1' } })),
    );
    expect(all.filter((r) => r.status === 429).length).toBeGreaterThanOrEqual(10);
  });

  it('un atacante desde otra IP no deja fuera al dueño de la cuenta', async () => {
    const t = makeTestApp();
    await t.createUser('admin', 'nimex@test');
    const attacker = { 'cf-connecting-ip': '198.51.100.7' };
    for (let i = 0; i < 10; i++) {
      await t.request('/api/v1/auth/login', { method: 'POST', headers: attacker, json: { email: 'nimex@test', password: 'mala-clave-1' } });
    }
    expect((await t.request('/api/v1/auth/login', { method: 'POST', headers: attacker, json: { email: 'nimex@test', password: PASSWORD } })).status).toBe(429);
    const owner = await t.request('/api/v1/auth/login', { method: 'POST', headers: { 'cf-connecting-ip': '192.168.1.40' }, json: { email: 'nimex@test', password: PASSWORD } });
    expect(owner.status).toBe(200);
  });

  it('bootstrapAdmin crea invitación para el primer admin y nada más', async () => {
    const t = makeTestApp({ env: { ADMIN_EMAIL: 'nimex@test' } });
    const first = bootstrapAdmin(t.db, t.config);
    expect(first.inviteUrl).toMatch(/^https:\/\/musica\.test\/invitacion\/[\w-]+$/);
    const token = first.inviteUrl!.split('/').pop()!;
    expect(await (await t.request(`/api/v1/auth/invite/${token}`)).json()).toEqual({ email: 'nimex@test', role: 'admin' });
    await t.createUser();
    expect(bootstrapAdmin(t.db, t.config)).toEqual({});
  });

  it('bootstrapAdmin con ADMIN_PASSWORD crea el admin directamente', async () => {
    const t = makeTestApp({ env: { ADMIN_EMAIL: 'nimex@test', ADMIN_PASSWORD: 'admin-pass-123' } });
    expect(bootstrapAdmin(t.db, t.config)).toEqual({});
    const token = await t.login('nimex@test', 'admin-pass-123');
    const me = (await (await t.request('/api/v1/auth/me', { token })).json()) as { user: { role: string } };
    expect(me.user.role).toBe('admin');
  });
});
