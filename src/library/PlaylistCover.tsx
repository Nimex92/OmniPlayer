import { Heart, ListMusic, Sparkles, TrendingUp, type LucideIcon } from 'lucide-react';
import { coverUrl } from '../api/client.ts';
import type { Track } from '../api/types.ts';

/** Portada de una lista: mosaico con cuatro carátulas, una sola si hay menos, o un icono si está vacía. */
export function PlaylistCover({ trackIds, className = '', size = 200 }: { trackIds: string[]; className?: string; size?: 200 | 600 }) {
  if (trackIds.length >= 4) {
    return (
      <span className={`grid aspect-square grid-cols-2 overflow-hidden bg-plum-2 ${className}`}>
        {trackIds.slice(0, 4).map((id) => (
          <img key={id} src={coverUrl(id)} alt="" loading="lazy" className="size-full object-cover" />
        ))}
      </span>
    );
  }
  if (trackIds[0]) return <img src={coverUrl(trackIds[0], size)} alt="" loading="lazy" className={`aspect-square bg-plum-2 object-cover ${className}`} />;
  return (
    <span className={`grid aspect-square place-items-center bg-plum-3 text-haze ${className}`}>
      <ListMusic className="size-[40%]" aria-hidden />
    </span>
  );
}

/** Portada de «Tus me gusta»: degradado de la marca con un corazón. */
export function LikedCover({ className = '' }: { className?: string }) {
  return (
    <span className={`bg-brand grid aspect-square place-items-center text-white ${className}`}>
      <Heart className="size-[42%] fill-current" aria-hidden />
    </span>
  );
}

/** Portadas de lo que no es una lista tuya: un icono sobre un degradado propio de cada cosa. */
function IconCover({ icon: Icon, gradient, className = '' }: { icon: LucideIcon; gradient: string; className?: string }) {
  return (
    <span className={`grid aspect-square place-items-center text-white ${className}`} style={{ backgroundImage: gradient }}>
      <Icon className="size-[42%]" aria-hidden />
    </span>
  );
}

export const WishCover = ({ className = '' }: { className?: string }) => (
  <IconCover icon={Sparkles} className={className} gradient="linear-gradient(135deg, hsl(190 70% 38%), hsl(266 60% 42%))" />
);
export const TopCover = ({ className = '' }: { className?: string }) => (
  <IconCover icon={TrendingUp} className={className} gradient="linear-gradient(135deg, hsl(320 65% 45%), hsl(266 60% 38%))" />
);

/**
 * Portada del mix: mosaico de álbumes distintos (no cuatro veces el mismo) con una franja de la marca, para que no se
 * confunda con un álbum.
 */
export function MixCover({ tracks, className = '', size = 200 }: { tracks: Track[]; className?: string; size?: 200 | 600 }) {
  const seen = new Set<string>();
  const covers: string[] = [];
  for (const t of tracks) {
    if (!t.hasCover || seen.has(t.albumId)) continue;
    seen.add(t.albumId);
    covers.push(t.id);
  }
  return (
    <span className={`relative block overflow-hidden ${className}`}>
      <PlaylistCover trackIds={covers} size={size} className="w-full" />
      <span className="bg-brand absolute inset-x-0 bottom-0 px-3 py-1.5 text-sm font-extrabold tracking-tight text-white">Mix del día</span>
    </span>
  );
}

/** «Piter-G, Piter G, David Guetta Feat. Estelle» → «Piter-G, David Guetta»: sin «feat.» ni grafías repetidas. */
export function mainArtists(tracks: Track[], n = 3): string {
  const seen = new Map<string, string>();
  for (const t of tracks) {
    // Solo se quitan las colaboraciones explícitas: «&», «x» o comas son parte de muchos nombres de grupo.
    const name = t.artist.split(/\s*[([]?\s*\b(?:feat\.?|ft\.|featuring)\s/i)[0]!.trim();
    const key = name.normalize('NFD').replace(/\p{M}/gu, '').toLowerCase().replace(/[^\p{L}\p{N}]/gu, '');
    if (key && !seen.has(key)) seen.set(key, name);
    if (seen.size >= n) break;
  }
  return [...seen.values()].join(', ');
}
