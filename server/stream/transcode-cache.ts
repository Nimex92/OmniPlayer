import { readdir, rename, rm, stat } from 'node:fs/promises';
import { existsSync } from 'node:fs';
import { join } from 'node:path';
import { transcodeAac } from '../ffmpeg.ts';

const GiB = 1024 ** 3;

/** Versiones ligeras (AAC) en disco. Una sola conversión a la vez por pista; nunca deja archivos a medias. */
export class TranscodeCache {
  private readonly inFlight = new Map<string, Promise<string>>();
  private readonly dir: string;
  private readonly maxBytes: number;
  private readonly convert: (src: string, dest: string) => Promise<void>;

  constructor(dir: string, maxBytes = 20 * GiB, convert = transcodeAac) {
    this.dir = dir;
    this.maxBytes = maxBytes;
    this.convert = convert;
  }

  get(trackId: string, srcAbs: string): Promise<string> {
    const dest = join(this.dir, `${trackId}.m4a`);
    if (existsSync(dest)) return Promise.resolve(dest);
    const running = this.inFlight.get(trackId);
    if (running) return running;
    const p = this.produce(dest, srcAbs).finally(() => this.inFlight.delete(trackId));
    this.inFlight.set(trackId, p);
    return p;
  }

  private async produce(dest: string, src: string): Promise<string> {
    const part = `${dest}.part`;
    try {
      await this.convert(src, part);
      await rename(part, dest);
    } catch (e) {
      await rm(part, { force: true });
      throw e;
    }
    await this.evict(dest).catch((e) => console.error('No se ha podido limpiar la caché de conversiones:', e));
    return dest;
  }

  /** Si la caché supera el máximo, borra las versiones usadas hace más tiempo (menos la recién creada). */
  private async evict(keep: string): Promise<void> {
    const files = await Promise.all(
      (await readdir(this.dir)).filter((f) => f.endsWith('.m4a')).map(async (f) => {
        const p = join(this.dir, f);
        const s = await stat(p);
        return { p, size: s.size, used: Math.max(s.atimeMs, s.mtimeMs) };
      }),
    );
    let total = files.reduce((n, f) => n + f.size, 0);
    for (const f of files.toSorted((a, b) => a.used - b.used)) {
      if (total <= this.maxBytes) break;
      if (f.p === keep) continue;
      await rm(f.p, { force: true });
      total -= f.size;
    }
  }
}
