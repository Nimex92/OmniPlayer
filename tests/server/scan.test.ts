import { execSync } from 'node:child_process';
import { describe, expect, it } from 'vitest';
import { existsSync, renameSync, statSync, readdirSync, copyFileSync, rmSync, mkdirSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';
import { loadConfig } from '../../server/config.ts';
import { openDatabase } from '../../server/db.ts';
import { scanLibrary } from '../../server/scanner/scan.ts';
import { readTrackFile } from '../../server/scanner/tags.ts';
import { makeAudio, retag } from '../fixtures/make-audio.ts';
import { tmpDir } from './helpers.ts';

function setup() {
  const music = tmpDir();
  const config = loadConfig({ DATA_DIR: tmpDir(), MUSIC_DIR: music });
  const db = openDatabase(config.dbPath);
  return { music, config, db };
}

type Row = Record<string, unknown>;
const tracks = (db: ReturnType<typeof openDatabase>) => db.prepare('SELECT * FROM tracks ORDER BY title').all() as Row[];

describe('lectura de etiquetas', () => {
  it('lee etiquetas de FLAC, MP3 y M4A', async () => {
    const dir = tmpDir();
    const tags = { title: 'Numb', artist: 'Linkin Park', album: 'Meteora', track: '13', disc: '1', date: '2003', genre: 'Rock' };
    for (const format of ['flac', 'mp3', 'm4a'] as const) {
      const f = makeAudio(dir, `x.${format}`, { format, seconds: 3, tags });
      const r = await readTrackFile(f, `x.${format}`);
      expect(r).toMatchObject({ title: 'Numb', artist: 'Linkin Park', album: 'Meteora', trackNo: 13, year: 2003, problem: null });
      expect(Math.abs(r.durationMs! - 3000)).toBeLessThan(150);
    }
  });

  it('archivo sin etiquetas usa nombre de archivo y carpeta', async () => {
    const dir = tmpDir();
    const f = makeAudio(dir, 'Piter G/PITER G EL VIOLADOR.mp3', { format: 'mp3' });
    const r = await readTrackFile(f, 'Piter G/PITER G EL VIOLADOR.mp3');
    expect(r).toMatchObject({ title: 'PITER G EL VIOLADOR', artist: 'Piter G', problem: 'sin etiquetas' });
  });

  it('quita el número de pista del nombre', async () => {
    const dir = tmpDir();
    const f = makeAudio(dir, 'David Guetta/05. Metro Music .flac');
    expect((await readTrackFile(f, 'David Guetta/05. Metro Music .flac')).title).toBe('Metro Music');
  });

  it('archivo ilegible se marca', async () => {
    const dir = tmpDir();
    writeFileSync(join(dir, 'roto.flac'), 'no soy audio');
    expect((await readTrackFile(join(dir, 'roto.flac'), 'roto.flac')).problem).toBe('no se puede leer');
  });
});

describe('escáner', () => {
  it('añade pistas con ID por audio y miniaturas de carátula', async () => {
    const { music, config, db } = setup();
    makeAudio(music, 'Linkin Park/01 Numb.flac', { tags: { title: 'Numb', artist: 'Linkin Park', album: 'Meteora' }, cover: true });
    makeAudio(music, 'Linkin Park/02 Faint.mp3', { format: 'mp3', freq: 550, tags: { title: 'Faint', artist: 'Linkin Park', album: 'Meteora' } });
    const r = await scanLibrary(db, config);
    expect(r).toMatchObject({ added: 2, updated: 0, removed: 0 });
    const rows = tracks(db);
    expect(rows.map((t) => t.title)).toEqual(['Faint', 'Numb']);
    expect(rows[0]!.id).toMatch(/^[0-9a-f]{32}$/);
    const numb = rows[1]!;
    expect(numb.has_cover).toBe(1);
    expect(Math.abs((numb.duration_ms as number) - 2000)).toBeLessThan(150); // la carátula no recorta el audio
    expect(existsSync(join(config.coverDir, `${numb.id}-200.jpg`))).toBe(true);
    expect(existsSync(join(config.coverDir, `${numb.id}-600.jpg`))).toBe(true);
  });

  it('usa cover.jpg de la carpeta si no hay carátula incrustada', async () => {
    const { music, config, db } = setup();
    makeAudio(music, 'Sum 41/a.flac', { tags: { title: 'A', artist: 'Sum 41' } });
    copyFileSync(makeCoverJpg(), join(music, 'Sum 41/cover.jpg'));
    await scanLibrary(db, config);
    expect(tracks(db)[0]!.has_cover).toBe(1);
  });

  it('mismo ID al cambiar etiquetas', async () => {
    const { music, config, db } = setup();
    const f = makeAudio(music, 'A/x.flac', { tags: { title: 'Uno', artist: 'A' } });
    await scanLibrary(db, config);
    const id = tracks(db)[0]!.id;
    retag(f, { title: 'Otro', artist: 'A' });
    const r = await scanLibrary(db, config);
    expect(r.updated).toBe(1);
    const rows = tracks(db);
    expect(rows).toHaveLength(1);
    expect(rows[0]).toMatchObject({ id, title: 'Otro' });
  });

  it('mismo ID al mover', async () => {
    const { music, config, db } = setup();
    makeAudio(music, 'A/x.flac', { tags: { title: 'Uno', artist: 'A' } });
    await scanLibrary(db, config);
    const id = tracks(db)[0]!.id;
    mkdirSync(join(music, 'B'));
    renameSync(join(music, 'A/x.flac'), join(music, 'B/y.flac'));
    await scanLibrary(db, config);
    expect(tracks(db)).toHaveLength(1);
    expect(db.prepare('SELECT path, track_id FROM files').all()).toEqual([{ path: 'B/y.flac', track_id: id }]);
    expect(tracks(db)[0]!.available).toBe(1);
  });

  it('duplicado: una pista y dos archivos', async () => {
    const { music, config, db } = setup();
    const f = makeAudio(music, 'A/x.flac', { tags: { title: 'Uno', artist: 'A' } });
    mkdirSync(join(music, 'copia'));
    copyFileSync(f, join(music, 'copia/x.flac'));
    await scanLibrary(db, config);
    expect(tracks(db)).toHaveLength(1);
    expect(db.prepare('SELECT COUNT(*) AS n FROM files').get()).toEqual({ n: 2 });
  });

  it('borrado: la pista queda no disponible y conserva sus escuchas', async () => {
    const { music, config, db } = setup();
    makeAudio(music, 'A/x.flac', { tags: { title: 'Uno', artist: 'A' } });
    await scanLibrary(db, config);
    const id = tracks(db)[0]!.id as string;
    db.prepare("INSERT INTO plays (track_id, started_at, client) VALUES (?, 0, 'web')").run(id);
    rmSync(join(music, 'A/x.flac'));
    const r = await scanLibrary(db, config);
    expect(r.removed).toBe(1);
    expect(tracks(db)[0]!.available).toBe(0);
    expect(db.prepare('SELECT COUNT(*) AS n FROM plays').get()).toEqual({ n: 1 });
  });

  it('incremental: sin cambios no reprocesa nada', async () => {
    const { music, config, db } = setup();
    makeAudio(music, 'A/x.flac', { tags: { title: 'Uno', artist: 'A' } });
    await scanLibrary(db, config);
    expect(await scanLibrary(db, config)).toMatchObject({ added: 0, updated: 0, removed: 0 });
  });

  it('nombre raro se escanea y se encuentra sin acentos', async () => {
    const { music, config, db } = setup();
    makeAudio(music, "Ñandú/04 «x», 'y' & z #1?.flac", { tags: { title: "«x», 'y' & z #1?", artist: 'Ñandú' } });
    await scanLibrary(db, config);
    expect(db.prepare("SELECT rowid FROM tracks_fts WHERE tracks_fts MATCH 'nandu*'").all()).toHaveLength(1);
  });

  it('ignora carpetas ocultas y formatos no admitidos', async () => {
    const { music, config, db } = setup();
    makeAudio(music, '.trash/x.flac');
    writeFileSync(join(music, 'tvshow.nfo'), 'x');
    expect((await scanLibrary(db, config)).added).toBe(0);
  });

  it('dos escaneos a la vez comparten la misma pasada', async () => {
    const { music, config, db } = setup();
    makeAudio(music, 'A/x.flac', { tags: { title: 'Uno', artist: 'A' } });
    const [a, b] = await Promise.all([scanLibrary(db, config), scanLibrary(db, config)]);
    expect(a).toBe(b);
  });

  it('no escribe en MUSIC_DIR', async () => {
    const { music, config, db } = setup();
    makeAudio(music, 'A/x.flac', { tags: { title: 'Uno', artist: 'A' }, cover: true });
    const before = snapshot(music);
    await scanLibrary(db, config);
    expect(snapshot(music)).toEqual(before);
  });
});

function snapshot(dir: string): string[] {
  return readdirSync(dir, { recursive: true, withFileTypes: true })
    .map((d) => join(d.parentPath, d.name))
    .map((p) => `${p}:${statSync(p).mtimeMs}:${statSync(p).size}`)
    .toSorted();
}

function makeCoverJpg(): string {
  const out = join(tmpDir(), 'cover.jpg');
  execSync(`ffmpeg -v error -y -f lavfi -i color=c=blue:s=64x64:d=1 -frames:v 1 ${out}`);
  return out;
}
