export type Quality = 'original' | 'light' | 'auto';
export type Variant = 'original' | 'light';

const LIGHT_MAX_KBPS = 192;

/** MP3 y AAC de poco bitrate ya son ligeros: se sirven tal cual. */
const isAlreadyLight = (t: { codec: string | null; bitrate: number | null }) =>
  !!t.codec && /layer 3|mp3|aac/i.test(t.codec) && (t.bitrate ?? Infinity) <= LIGHT_MAX_KBPS;

export function chooseVariant(track: { codec: string | null; bitrate: number | null }, requested: Quality, home: boolean): Variant {
  const wanted: Variant = requested === 'auto' ? (home ? 'original' : 'light') : requested;
  return wanted === 'light' && isAlreadyLight(track) ? 'original' : wanted;
}

export function parseQuality(v: string | undefined): Quality {
  return v === 'original' || v === 'light' ? v : 'auto';
}

const ipv4ToInt = (ip: string): number | null => {
  const parts = ip.split('.');
  if (parts.length !== 4) return null;
  let n = 0;
  for (const p of parts) {
    const b = Number(p);
    if (!/^\d{1,3}$/.test(p) || b > 255) return null;
    n = n * 256 + b;
  }
  return n;
};

function inCidr(ip: string, cidr: string): boolean {
  const [net, bitsStr] = cidr.split('/');
  const a = ipv4ToInt(ip);
  const b = ipv4ToInt(net ?? '');
  const bits = Number(bitsStr ?? 32);
  if (a === null || b === null || !(bits >= 0 && bits <= 32)) return false;
  if (bits === 0) return true;
  const mask = 2 ** 32 - 2 ** (32 - bits);
  return (a & mask) >>> 0 === (b & mask) >>> 0;
}

/** La petición viene de casa: IP de la LAN o la IP pública de casa (si entra por el túnel). */
export function isHomeIp(ip: string, homeNetworks: string[], homePublicIp: string | null): boolean {
  const clean = ip.replace(/^::ffff:/, '');
  if (!clean) return false;
  if (homePublicIp && clean === homePublicIp) return true;
  return homeNetworks.some((n) => inCidr(clean, n));
}

/** IP pública de casa: la de la configuración o, si no hay, la que diga ipify (refrescada cada hora). */
export function homePublicIpResolver(fixed: string | undefined, fetchIp: () => Promise<string> = defaultFetchIp): () => Promise<string | null> {
  if (fixed) return async () => fixed;
  let cached: { ip: string | null; at: number } | null = null;
  let pending: Promise<string | null> | null = null;
  return async () => {
    if (cached && Date.now() - cached.at < 60 * 60_000) return cached.ip;
    pending ??= fetchIp()
      .then((ip) => ip.trim() || null)
      .catch(() => null)
      .then((ip) => {
        cached = { ip, at: Date.now() };
        pending = null;
        return ip;
      });
    return pending;
  };
}

async function defaultFetchIp(): Promise<string> {
  const res = await fetch('https://api.ipify.org', { signal: AbortSignal.timeout(3000) });
  if (!res.ok) throw new Error(`ipify ${res.status}`);
  return res.text();
}
