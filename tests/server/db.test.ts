import { describe, expect, it } from 'vitest';
import { mkdtempSync, existsSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { DatabaseSync } from 'node:sqlite';
import { MIGRATIONS, openDatabase } from '../../server/db.ts';
import { loadConfig } from '../../server/config.ts';

const tmp = () => mkdtempSync(join(tmpdir(), 'omniplayer-'));

describe('base de datos', () => {
  it('migra una base vacía', () => {
    const db = openDatabase(':memory:');
    expect((db.prepare('PRAGMA user_version').get() as { user_version: number }).user_version).toBe(7);
    const names = (db.prepare("SELECT name FROM sqlite_master WHERE type IN ('table','view')").all() as { name: string }[]).map((r) => r.name);
    for (const t of ['users', 'sessions', 'invites', 'tracks', 'track_overrides', 'files', 'tracks_view', 'plays', 'tracks_fts', 'likes', 'playlists', 'playlist_entries', 'playback', 'deezer_artists', 'deezer_cache', 'downloads', 'videos', 'saved_playlists']) {
      expect(names).toContain(t);
    }
  });

  it('tracks_view aplica overrides', () => {
    const db = openDatabase(':memory:');
    db.prepare("INSERT INTO tracks (id, available, title, artist, album, added_at, updated_at) VALUES ('t1', 1, 'A', 'Art', 'Alb', 0, 0)").run();
    db.prepare("INSERT INTO track_overrides (track_id, title) VALUES ('t1', 'B')").run();
    const row = db.prepare("SELECT title, artist, album_key, artist_key FROM tracks_view WHERE id = 't1'").get() as Record<string, string>;
    expect(row.title).toBe('B');
    expect(row.artist).toBe('Art');
    expect(row.artist_key).toBe('art');
    expect(row.album_key).toBe('art\u001falb');
  });

  it('FTS5 disponible y sin acentos', () => {
    const db = openDatabase(':memory:');
    db.prepare("INSERT INTO tracks_fts (rowid, title, artist, album) VALUES (1, 'a', 'Ñandú', 'x')").run();
    expect(db.prepare("SELECT rowid FROM tracks_fts WHERE tracks_fts MATCH 'a*'").all()).toHaveLength(1);
    expect(db.prepare("SELECT rowid FROM tracks_fts WHERE tracks_fts MATCH 'nandu*'").all()).toHaveLength(1);
  });

  it('plays.user_id queda a NULL al borrar el usuario', () => {
    const db = openDatabase(':memory:');
    db.prepare("INSERT INTO users (id, email, name, role, created_at) VALUES ('u1', 'a@b', 'A', 'user', 0)").run();
    db.prepare("INSERT INTO plays (user_id, track_id, started_at, ms_played, completed, client) VALUES ('u1', 't', 0, 0, 0, 'web')").run();
    db.prepare("DELETE FROM users WHERE id = 'u1'").run();
    expect(db.prepare('SELECT user_id FROM plays').get()).toEqual({ user_id: null });
  });

  it('loadConfig crea el árbol de DATA_DIR', () => {
    const dataDir = tmp();
    const config = loadConfig({ DATA_DIR: dataDir, MUSIC_DIR: tmp() });
    for (const d of ['db', 'cache/transcodes', 'cache/covers', 'uploads', 'backups', 'avatars']) expect(existsSync(join(dataDir, d))).toBe(true);
    expect(config.homeNetworks).toEqual(['192.168.1.0/24']);
    expect(config.port).toBe(3000);
  });

  it('las listas de antes de la migración 7 siguen privadas', () => {
    const path = join(tmp(), 'old.db');
    const old = new DatabaseSync(path);
    old.exec('PRAGMA foreign_keys = ON');
    for (const m of MIGRATIONS.slice(0, 6)) old.exec(m);
    old.exec('PRAGMA user_version = 6');
    old.exec("INSERT INTO users (id, email, name, role, created_at) VALUES ('u1', 'a@b', 'A', 'user', 0)");
    old.exec("INSERT INTO playlists (id, user_id, name, created_at, updated_at) VALUES ('p1', 'u1', 'Vieja', 0, 0)");
    old.close();
    const db = openDatabase(path);
    expect((db.prepare('PRAGMA user_version').get() as { user_version: number }).user_version).toBe(7);
    expect(db.prepare('SELECT is_public FROM playlists').get()).toEqual({ is_public: 0 });
    db.close();
  });
});
