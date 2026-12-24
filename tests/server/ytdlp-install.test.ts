import { mkdirSync, readFileSync, statSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';
import { describe, expect, it } from 'vitest';
import { installYtdlp } from '../../server/downloads/install.ts';
import { tmpDir } from './helpers.ts';

describe('preparar yt-dlp', () => {
  it('copia el de la imagen a DATA_DIR/bin (donde se puede actualizar solo), ejecutable', async () => {
    const d = tmpDir();
    const image = join(d, 'imagen-yt-dlp');
    writeFileSync(image, '#!/bin/sh\necho v1\n');
    const bin = join(d, 'data', 'bin', 'yt-dlp');
    expect(await installYtdlp(bin, image)).toBe(true);
    expect(readFileSync(bin, 'utf8')).toContain('v1');
    expect(statSync(bin).mode & 0o111).not.toBe(0);
  });

  it('si ya está (quizá actualizado), no lo pisa con el de la imagen', async () => {
    const d = tmpDir();
    const image = join(d, 'imagen-yt-dlp');
    writeFileSync(image, 'viejo');
    mkdirSync(join(d, 'bin'));
    const bin = join(d, 'bin', 'yt-dlp');
    writeFileSync(bin, 'actualizado');
    expect(await installYtdlp(bin, image)).toBe(true);
    expect(readFileSync(bin, 'utf8')).toBe('actualizado');
  });

  it('sin yt-dlp en la imagen (desarrollo), no falla: las descargas darán error claro', async () => {
    const d = tmpDir();
    expect(await installYtdlp(join(d, 'bin', 'yt-dlp'), join(d, 'no-existe'))).toBe(false);
  });
});
