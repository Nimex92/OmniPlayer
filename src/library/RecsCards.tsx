import type { ReactNode } from 'react';
import { Link } from 'react-router-dom';
import { Play } from 'lucide-react';
import type { DiscoverArtist } from '../api/types.ts';
import { externalPicture } from './recs.ts';

/** Tarjeta de algo hecho para ti (mix, lo más escuchado): portada, título, una línea y ▶ al pasar el ratón. */
export function CollectionCard({ to, title, subtitle, cover, onPlay }: { to: string; title: string; subtitle: string; cover: ReactNode; onPlay?: () => void }) {
  return (
    <div className="group rounded-md transition-colors md:p-3 md:hover:bg-plum-2 md:focus-within:bg-plum-2">
      <div className="relative">
        <Link to={to} tabIndex={-1} aria-hidden className="block overflow-hidden rounded-md shadow-[0_8px_24px_rgb(0_0_0/0.45)]">
          {cover}
        </Link>
        {onPlay && (
          <button
            type="button"
            aria-label={`Reproducir ${title}`}
            onClick={onPlay}
            className="bg-brand absolute right-2 bottom-2 hidden size-12 translate-y-2 place-items-center rounded-full text-white opacity-0 shadow-lg shadow-black/50 transition group-hover:translate-y-0 group-hover:opacity-100 hover:scale-105 focus-visible:translate-y-0 focus-visible:opacity-100 md:grid"
          >
            <Play className="size-5 translate-x-px fill-current" aria-hidden />
          </button>
        )}
      </div>
      <Link to={to} className="block">
        <span className="mt-2 block truncate font-semibold">{title}</span>
        <span className="line-clamp-2 text-sm text-haze">{subtitle}</span>
      </Link>
    </div>
  );
}

/** Artista de fuera de tu biblioteca: foto redonda (vía el servidor) y a quién se parece. */
export function ExternalArtistCard({ artist: a }: { artist: DiscoverArtist }) {
  return (
    <Link to={`/descubre/${a.deezerId}`} className="block rounded-md transition-colors md:p-3 md:hover:bg-plum-2">
      <img src={externalPicture(a.deezerId)} alt="" loading="lazy" className="aspect-square w-full rounded-full bg-plum-2 object-cover shadow-[0_8px_24px_rgb(0_0_0/0.45)]" />
      <span className="mt-2 block truncate font-semibold">{a.name}</span>
      <span className="line-clamp-2 text-sm text-haze">Como {a.because.join(' y ')}</span>
    </Link>
  );
}
