import type { Context } from 'hono';
import { getConnInfo } from '@hono/node-server/conninfo';

export class HttpError extends Error {
  readonly status: number;
  readonly extra: Record<string, unknown> | undefined;
  constructor(status: number, message: string, extra?: Record<string, unknown>) {
    super(message);
    this.status = status;
    this.extra = extra;
  }
}

export function str(v: unknown, field: string, opts: { min?: number; max?: number } = {}): string {
  if (typeof v !== 'string') throw new HttpError(400, `Falta el campo «${field}».`);
  const s = v.trim();
  if (s.length < (opts.min ?? 1)) throw new HttpError(400, `El campo «${field}» es demasiado corto.`);
  if (s.length > (opts.max ?? 1000)) throw new HttpError(400, `El campo «${field}» es demasiado largo.`);
  return s;
}

export function int(v: unknown, field: string, opts: { min?: number; max?: number } = {}): number {
  const n = typeof v === 'string' && v.trim() !== '' ? Number(v) : v;
  if (typeof n !== 'number' || !Number.isInteger(n)) throw new HttpError(400, `El campo «${field}» tiene que ser un número entero.`);
  if (opts.min !== undefined && n < opts.min) throw new HttpError(400, `El campo «${field}» es demasiado pequeño.`);
  if (opts.max !== undefined && n > opts.max) throw new HttpError(400, `El campo «${field}» es demasiado grande.`);
  return n;
}

export function errorHandler(err: Error, c: Context): Response {
  if (err instanceof HttpError) return c.json({ error: err.message, ...err.extra }, err.status as 400);
  console.error(err);
  return c.json({ error: 'Error interno del servidor.' }, 500);
}

/** IP del cliente: la que da Cloudflare, si no la primera de X-Forwarded-For (nginx/Traefik), si no la del socket. */
export function clientIp(c: Context): string {
  const cf = c.req.header('cf-connecting-ip')?.trim();
  if (cf) return cf;
  const xff = c.req.header('x-forwarded-for')?.split(',')[0]?.trim();
  if (xff) return xff;
  try {
    return getConnInfo(c).remote.address ?? '';
  } catch {
    return '';
  }
}
