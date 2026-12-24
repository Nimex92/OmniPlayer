/** Cliente de la API v1. La sesión va en la cookie; un 401 avisa a la app para mandar a «Entrar». */

export class ApiError extends Error {
  readonly status: number;
  readonly data: Record<string, unknown>;
  constructor(status: number, message: string, data: Record<string, unknown> = {}) {
    super(message);
    this.status = status;
    this.data = data;
  }
}

export class UnauthorizedError extends ApiError {}

export const UNAUTHORIZED_EVENT = 'op:unauthorized';

export async function api<T>(path: string, init: RequestInit & { json?: unknown } = {}): Promise<T> {
  const headers = new Headers(init.headers);
  let body = init.body;
  if (init.json !== undefined) {
    headers.set('content-type', 'application/json');
    body = JSON.stringify(init.json);
  }
  let res: Response;
  try {
    res = await fetch(`/api/v1${path}`, { ...init, headers, body, credentials: 'include' });
  } catch {
    throw new ApiError(0, 'No hay conexión con el servidor. Comprueba tu conexión a internet.');
  }
  if (res.status === 204) return undefined as T;
  const data = (await res.json().catch(() => ({}))) as Record<string, unknown>;
  if (!res.ok) {
    const message = typeof data.error === 'string' ? data.error : `Error ${res.status}`;
    if (res.status === 401 && !path.startsWith('/auth/login') && !path.startsWith('/auth/invite')) {
      window.dispatchEvent(new Event(UNAUTHORIZED_EVENT));
      throw new UnauthorizedError(401, message, data);
    }
    throw new ApiError(res.status, message, data);
  }
  return data as T;
}

export const coverUrl = (trackId: string, size: 200 | 600 = 200) => `/api/v1/tracks/${trackId}/cover?size=${size}`;
/** Foto de perfil de una persona; la versión cambia al subir otra (así el navegador no enseña la vieja). */
export const avatarUrl = (userId: string, version: number) => `/api/v1/users/${userId}/avatar?v=${version}`;
