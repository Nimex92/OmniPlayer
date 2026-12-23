import { Heart, ListMusic } from 'lucide-react';
import { coverUrl } from '../api/client.ts';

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
