import { Heart } from 'lucide-react';
import type { Track } from '../api/types.ts';
import { useLikedIds, useToggleLike } from './mine.ts';

/** Corazón de «me gusta». `quiet`: en las filas, solo se ve al pasar por encima o si ya le gusta. */
export function LikeButton({ track, className = 'size-8', quiet = false }: { track: Track; className?: string; quiet?: boolean }) {
  const liked = useLikedIds().data?.has(track.id) ?? false;
  const toggle = useToggleLike();
  return (
    <button
      type="button"
      aria-label="Me gusta"
      aria-pressed={liked}
      title={liked ? 'Quitar de Tus me gusta' : 'Añadir a Tus me gusta'}
      onClick={(e) => {
        e.stopPropagation();
        toggle.mutate({ track, liked: !liked });
      }}
      className={`grid shrink-0 place-items-center rounded-full transition hover:scale-110 ${liked ? 'text-orchid' : 'text-haze hover:text-fog'} ${
        quiet && !liked ? 'opacity-0 group-hover:opacity-100 focus-visible:opacity-100' : ''
      } ${className}`}
    >
      <Heart className={`size-[55%] ${liked ? 'fill-current' : ''}`} aria-hidden />
    </button>
  );
}
