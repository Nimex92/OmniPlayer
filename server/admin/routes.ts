import { Hono } from 'hono';
import { rmSync } from 'node:fs';
import { join } from 'node:path';
import type { DatabaseSync } from 'node:sqlite';
import type { Config } from '../config.ts';
import type { Role, UserRow } from '../db.ts';
import { createInvite, email, inviteUrl, readJson, toPublic, type AppEnv, type Auth } from '../auth.ts';
import { HttpError } from '../http.ts';
import { isScanning, type ScanResult } from '../scanner/scan.ts';

const role = (v: unknown): Role => {
  if (v !== 'admin' && v !== 'user') throw new HttpError(400, 'El rol tiene que ser «admin» o «user».');
  return v;
};

export function adminRoutes(db: DatabaseSync, config: Config, auth: Auth, now: () => number, scan: () => Promise<ScanResult>): Hono<AppEnv> {
  const r = new Hono<AppEnv>();
  r.use('/admin/*', auth.requireUser, auth.requireAdmin);

  const userById = (id: string) => db.prepare('SELECT * FROM users WHERE id = ?').get(id) as UserRow | undefined;

  /** Falla si el cambio dejaría la app sin ningún administrador activo. */
  const ensureAdminsRemain = (target: UserRow, change: { role?: Role; disabled?: boolean; deleted?: boolean }) => {
    const losesAdmin = target.role === 'admin' && !target.disabled && (change.deleted || change.disabled || (change.role && change.role !== 'admin'));
    if (!losesAdmin) return;
    const { n } = db.prepare("SELECT COUNT(*) AS n FROM users WHERE role = 'admin' AND disabled = 0").get() as { n: number };
    if (n <= 1) throw new HttpError(409, 'Tiene que quedar al menos un administrador.');
  };

  r.get('/admin/users', (c) => {
    const users = (db.prepare('SELECT * FROM users ORDER BY created_at').all() as unknown as UserRow[]).map((u) => ({
      ...toPublic(u), disabled: u.disabled === 1, createdAt: u.created_at, lastLoginAt: u.last_login_at,
    }));
    const invites = (db.prepare('SELECT * FROM invites WHERE expires_at > ? ORDER BY created_at DESC').all(now()) as { token_hash: string; email: string; role: Role; created_at: number; expires_at: number }[]).map((i) => ({
      id: i.token_hash, email: i.email, role: i.role, createdAt: i.created_at, expiresAt: i.expires_at,
    }));
    return c.json({ users, invites });
  });

  r.post('/admin/invites', async (c) => {
    const b = await readJson(c);
    const addr = email(b.email);
    if (db.prepare('SELECT 1 FROM users WHERE email = ?').get(addr)) throw new HttpError(409, 'Ya hay una cuenta con ese correo.');
    const token = createInvite(db, now(), addr, role(b.role ?? 'user'), c.get('user').id);
    return c.json({ url: inviteUrl(config, token) });
  });

  r.delete('/admin/invites/:id', (c) => {
    db.prepare('DELETE FROM invites WHERE token_hash = ?').run(c.req.param('id'));
    return c.body(null, 204);
  });

  r.patch('/admin/users/:id', async (c) => {
    const target = userById(c.req.param('id'));
    if (!target) throw new HttpError(404, 'No existe ese usuario.');
    const b = await readJson(c);
    const change: { role?: Role; disabled?: boolean } = {};
    if (b.role !== undefined) change.role = role(b.role);
    if (b.disabled !== undefined) change.disabled = b.disabled === true;
    ensureAdminsRemain(target, change);
    if (change.role) db.prepare('UPDATE users SET role = ? WHERE id = ?').run(change.role, target.id);
    if (change.disabled !== undefined) {
      db.prepare('UPDATE users SET disabled = ? WHERE id = ?').run(change.disabled ? 1 : 0, target.id);
      if (change.disabled) db.prepare('DELETE FROM sessions WHERE user_id = ?').run(target.id);
    }
    return c.json({ user: toPublic(userById(target.id)!) });
  });

  r.delete('/admin/users/:id', (c) => {
    const target = userById(c.req.param('id'));
    if (!target) throw new HttpError(404, 'No existe ese usuario.');
    ensureAdminsRemain(target, { deleted: true });
    db.prepare('DELETE FROM users WHERE id = ?').run(target.id);
    rmSync(join(config.avatarDir, `${target.id}.jpg`), { force: true });
    return c.body(null, 204);
  });

  r.get('/admin/library', (c) => {
    const counts = db.prepare(
      'SELECT COUNT(*) AS tracks, COUNT(DISTINCT artist_key) AS artists, COUNT(DISTINCT album_key) AS albums FROM tracks_view WHERE available = 1',
    ).get() as { tracks: number; artists: number; albums: number };
    const { bytes } = db.prepare('SELECT COALESCE(SUM(size), 0) AS bytes FROM files').get() as { bytes: number };
    const last = db.prepare("SELECT value FROM meta WHERE key = 'last_scan'").get() as { value: string } | undefined;
    return c.json({ ...counts, bytes, lastScan: last ? JSON.parse(last.value) : null, scanning: isScanning(db) });
  });

  r.post('/admin/library/scan', (c) => {
    void scan().catch((e) => console.error('No se ha podido escanear la biblioteca:', e));
    return c.json({ ok: true }, 202);
  });

  r.get('/admin/library/problems', (c) => {
    const items = db.prepare(
      `SELECT path, problem FROM files WHERE problem IS NOT NULL
       UNION ALL
       SELECT path, 'duplicado' FROM files WHERE track_id IN (SELECT track_id FROM files WHERE track_id IS NOT NULL GROUP BY track_id HAVING COUNT(*) > 1)
       ORDER BY path`,
    ).all();
    return c.json({ items });
  });

  return r;
}
