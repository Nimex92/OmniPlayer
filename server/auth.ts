import { Hono, type Context, type MiddlewareHandler } from 'hono';
import { deleteCookie, getCookie, setCookie } from 'hono/cookie';
import type { DatabaseSync } from 'node:sqlite';
import type { Config } from './config.ts';
import type { Role, UserRow } from './db.ts';
import { HttpError, clientIp, str } from './http.ts';
import { DUMMY_HASH, hashPassword, hashPasswordSync, newId, randomToken, sha256, verifyPassword } from './security.ts';

export const COOKIE = 'op_session';
const DAY = 86_400_000;
export const SESSION_TTL = 90 * DAY;
export const INVITE_TTL = 7 * DAY;
const LOGIN_WINDOW = 15 * 60_000;
const LOGIN_MAX_FAILS = 10;

export interface PublicUser {
  id: string;
  email: string;
  name: string;
  role: Role;
}

export type AppEnv = { Variables: { user: PublicUser; sessionHash: string } };

export const toPublic = (u: UserRow): PublicUser => ({ id: u.id, email: u.email, name: u.name, role: u.role });

export async function readJson(c: Context): Promise<Record<string, unknown>> {
  try {
    const b: unknown = await c.req.json();
    return b && typeof b === 'object' ? (b as Record<string, unknown>) : {};
  } catch {
    throw new HttpError(400, 'El cuerpo de la petición no es JSON válido.');
  }
}

export function password(v: unknown): string {
  if (typeof v !== 'string' || v.length < 8) throw new HttpError(400, 'La contraseña tiene que tener al menos 8 caracteres.');
  if (v.length > 200) throw new HttpError(400, 'La contraseña es demasiado larga.');
  return v;
}

export function email(v: unknown): string {
  const s = str(v, 'correo', { max: 200 }).toLowerCase();
  if (!/^[^\s@]+@[^\s@]+$/.test(s)) throw new HttpError(400, 'El correo no es válido.');
  return s;
}

/** Crea una invitación (sustituye las anteriores de ese correo) y devuelve el token en claro. */
export function createInvite(db: DatabaseSync, now: number, addr: string, role: Role, createdBy: string | null): string {
  const token = randomToken();
  db.prepare('DELETE FROM invites WHERE email = ?').run(addr);
  db.prepare('INSERT INTO invites (token_hash, email, role, created_by, created_at, expires_at) VALUES (?, ?, ?, ?, ?, ?)').run(
    sha256(token), addr, role, createdBy, now, now + INVITE_TTL,
  );
  return token;
}

export const inviteUrl = (config: Config, token: string) => `${config.publicUrl}/invitacion/${token}`;

/** Al arrancar sin usuarios: crea el primer administrador (con ADMIN_PASSWORD) o una invitación para él. */
export function bootstrapAdmin(db: DatabaseSync, config: Config, now = Date.now()): { inviteUrl?: string } {
  const { n } = db.prepare('SELECT COUNT(*) AS n FROM users').get() as { n: number };
  if (n > 0 || !config.adminEmail) return {};
  if (config.adminPassword) {
    db.prepare('INSERT INTO users (id, email, name, role, password_hash, created_at) VALUES (?, ?, ?, ?, ?, ?)').run(
      newId(), config.adminEmail, config.adminEmail.split('@')[0]!, 'admin', hashPasswordSync(config.adminPassword), now,
    );
    return {};
  }
  return { inviteUrl: inviteUrl(config, createInvite(db, now, config.adminEmail, 'admin', null)) };
}

/** Límite de intentos fallidos de inicio de sesión, por IP y por correo. */
class LoginLimiter {
  private fails = new Map<string, { count: number; first: number }>();
  blocked(keys: string[], now: number): boolean {
    return keys.some((k) => {
      const e = this.fails.get(k);
      if (e && now - e.first > LOGIN_WINDOW) this.fails.delete(k);
      return (this.fails.get(k)?.count ?? 0) >= LOGIN_MAX_FAILS;
    });
  }
  fail(keys: string[], now: number) {
    for (const k of keys) {
      const e = this.fails.get(k);
      if (!e || now - e.first > LOGIN_WINDOW) this.fails.set(k, { count: 1, first: now });
      else e.count++;
    }
  }
  reset(key: string) {
    this.fails.delete(key);
  }
}

const setSessionCookie = (c: Context, token: string) =>
  setCookie(c, COOKIE, token, { httpOnly: true, secure: true, sameSite: 'Lax', path: '/', maxAge: SESSION_TTL / 1000 });

const tokenOf = (c: Context): string | undefined => {
  const h = c.req.header('authorization');
  if (h?.startsWith('Bearer ')) return h.slice(7).trim() || undefined;
  return getCookie(c, COOKIE);
};

const requireAdmin: MiddlewareHandler<AppEnv> = async (c, next) => {
  if (c.get('user').role !== 'admin') throw new HttpError(403, 'Solo para administradores.');
  await next();
};

export interface Auth {
  requireUser: MiddlewareHandler<AppEnv>;
  requireAdmin: MiddlewareHandler<AppEnv>;
  routes: Hono<AppEnv>;
}

export function makeAuth(db: DatabaseSync, now: () => number): Auth {
  const limiter = new LoginLimiter();
  const q = {
    userByEmail: db.prepare('SELECT * FROM users WHERE email = ?'),
    session: db.prepare(
      'SELECT u.*, s.last_seen_at AS s_last_seen FROM sessions s JOIN users u ON u.id = s.user_id WHERE s.token_hash = ? AND s.expires_at > ?',
    ),
    touch: db.prepare('UPDATE sessions SET last_seen_at = ?, expires_at = ? WHERE token_hash = ?'),
    insertSession: db.prepare('INSERT INTO sessions (token_hash, user_id, created_at, last_seen_at, expires_at, user_agent) VALUES (?, ?, ?, ?, ?, ?)'),
    deleteSession: db.prepare('DELETE FROM sessions WHERE token_hash = ?'),
    invite: db.prepare('SELECT * FROM invites WHERE token_hash = ? AND expires_at > ?'),
  };

  const startSession = (c: Context, user: UserRow) => {
    const token = randomToken();
    const t = now();
    q.insertSession.run(sha256(token), user.id, t, t, t + SESSION_TTL, (c.req.header('user-agent') ?? '').slice(0, 200));
    db.prepare('UPDATE users SET last_login_at = ? WHERE id = ?').run(t, user.id);
    setSessionCookie(c, token);
    return c.json({ token, user: toPublic(user) });
  };

  const requireUser: MiddlewareHandler<AppEnv> = async (c, next) => {
    const token = tokenOf(c);
    const hash = token ? sha256(token) : '';
    const row = token ? (q.session.get(hash, now()) as (UserRow & { s_last_seen: number }) | undefined) : undefined;
    if (!row || row.disabled) {
      if (getCookie(c, COOKIE)) deleteCookie(c, COOKIE, { path: '/', secure: true });
      throw new HttpError(401, 'Tu sesión ha caducado. Vuelve a iniciar sesión.');
    }
    // Sesión deslizante: como mucho una escritura al día.
    if (now() - row.s_last_seen > DAY) {
      q.touch.run(now(), now() + SESSION_TTL, hash);
      if (getCookie(c, COOKIE) === token) setSessionCookie(c, token!);
    }
    c.set('user', toPublic(row));
    c.set('sessionHash', hash);
    await next();
  };

  const routes = new Hono<AppEnv>();

  routes.post('/auth/login', async (c) => {
    const b = await readJson(c);
    const addr = email(b.email);
    const pass = typeof b.password === 'string' ? b.password : '';
    const keys = [`ip:${clientIp(c)}`, `email:${addr}`];
    if (limiter.blocked(keys, now())) throw new HttpError(429, 'Demasiados intentos. Espera unos minutos.');
    const user = q.userByEmail.get(addr) as UserRow | undefined;
    const ok = await verifyPassword(pass, user?.password_hash ?? DUMMY_HASH);
    if (!user || !user.password_hash || !ok) {
      limiter.fail(keys, now());
      throw new HttpError(401, 'Correo o contraseña incorrectos.');
    }
    if (user.disabled) throw new HttpError(403, 'Tu cuenta está desactivada. Habla con el administrador.');
    limiter.reset(`email:${addr}`);
    return startSession(c, user);
  });

  routes.post('/auth/logout', (c) => {
    const token = tokenOf(c);
    if (token) q.deleteSession.run(sha256(token));
    deleteCookie(c, COOKIE, { path: '/', secure: true });
    return c.json({ ok: true });
  });

  routes.get('/auth/me', requireUser, (c) => c.json({ user: c.get('user') }));

  const findInvite = (token: string) => {
    const inv = q.invite.get(sha256(token), now()) as { email: string; role: Role; token_hash: string } | undefined;
    if (!inv) throw new HttpError(404, 'La invitación no existe o ha caducado.');
    return inv;
  };

  routes.get('/auth/invite/:token', (c) => {
    const inv = findInvite(c.req.param('token'));
    return c.json({ email: inv.email, role: inv.role });
  });

  routes.post('/auth/invite/:token', async (c) => {
    const inv = findInvite(c.req.param('token'));
    const b = await readJson(c);
    const name = str(b.name, 'nombre', { max: 80 });
    const pass = password(b.password);
    if (q.userByEmail.get(inv.email)) throw new HttpError(409, 'Ya existe una cuenta con ese correo. Inicia sesión.');
    const user: UserRow = {
      id: newId(), email: inv.email.toLowerCase(), name, role: inv.role, password_hash: await hashPassword(pass),
      disabled: 0, created_at: now(), last_login_at: null,
    };
    db.prepare('INSERT INTO users (id, email, name, role, password_hash, created_at) VALUES (?, ?, ?, ?, ?, ?)').run(
      user.id, user.email, user.name, user.role, user.password_hash, user.created_at,
    );
    db.prepare('DELETE FROM invites WHERE email = ?').run(user.email);
    return startSession(c, user);
  });

  return { requireUser, requireAdmin, routes };
}
