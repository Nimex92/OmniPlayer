import { Disc3 } from 'lucide-react';
import { coverUrl } from '../api/client.ts';

/**
 * Carátula cuadrada; sin carátula, un disco sobre el degradado de la marca.
 * El tamaño y el redondeo los pone quien la usa (className): aquí no hay ancho por defecto, o chocaría con «size-12».
 */
export function Cover({ trackId, alt, size = 200, className = '' }: { trackId: string | null; alt: string; size?: 200 | 600; className?: string }) {
  if (!trackId) {
    return (
      <div role="img" aria-label={alt} className={`grid aspect-square place-items-center bg-plum-2 ${className}`}>
        <Disc3 className="size-1/3 text-violet/70" aria-hidden />
      </div>
    );
  }
  return <img src={coverUrl(trackId, size)} alt={alt} loading="lazy" decoding="async" className={`aspect-square bg-plum-2 object-cover ${className}`} />;
}
