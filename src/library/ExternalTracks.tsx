import { Check, Pause, Play, Plus, X } from 'lucide-react';
import type { ExternalTrack, WishlistItem, WishStatus } from '../api/types.ts';
import { togglePreview, usePreview } from '../player/preview.ts';
import { formatTime } from '../ui/format.ts';
import { Equalizer } from './TrackList.tsx';
import { externalCover, useWish } from './recs.ts';

/** Botón de fragmento de 30 s: ▶ / ⏸, y las barras mientras suena. */
export function PreviewButton({ id, title }: { id: number; title: string }) {
  const active = usePreview((s) => s.id === id && s.playing);
  return (
    <button
      type="button"
      onClick={() => togglePreview(id)}
      aria-label={`${active ? 'Pausar' : 'Escuchar'} fragmento de ${title}`}
      title="Fragmento de 30 segundos"
      className={`grid size-10 shrink-0 place-items-center rounded-full transition hover:scale-105 ${active ? 'bg-fog text-ink' : 'bg-fog/10 text-fog hover:bg-fog/20'}`}
    >
      {active ? <Pause className="size-4 fill-current" aria-hidden /> : <Play className="size-4 translate-x-px fill-current" aria-hidden />}
    </button>
  );
}

function Row({ id, title, line, durationMs, children }: { id: number; title: string; line: string; durationMs: number | null; children: React.ReactNode }) {
  const active = usePreview((s) => s.id === id && s.playing);
  return (
    <li className="flex items-center gap-3 rounded-md px-2 py-2 transition-colors hover:bg-fog/8 md:gap-4 md:px-4">
      <PreviewButton id={id} title={title} />
      <img src={externalCover(id)} alt="" loading="lazy" className="size-11 shrink-0 rounded bg-plum-2 object-cover" />
      <span className="min-w-0 flex-1">
        <span className={`flex items-center gap-2 truncate font-medium ${active ? 'text-lilac' : ''}`}>
          {active && <Equalizer playing />}
          <span className="truncate">{title}</span>
        </span>
        <span className="block truncate text-sm text-haze">{line}</span>
      </span>
      <span className="hidden w-10 text-right text-sm text-haze tabular-nums md:block">{formatTime(durationMs)}</span>
      {children}
    </li>
  );
}

/** Canciones de un artista de fuera: fragmento y «La quiero». */
export function ExternalTrackList({ artist, tracks }: { artist: string; tracks: ExternalTrack[] }) {
  const wish = useWish();
  return (
    <ul aria-label={`Canciones de ${artist}`} className="flex flex-col">
      {tracks.map((t) => (
        <Row key={t.deezerId} id={t.deezerId} title={t.title} line={t.album} durationMs={t.durationMs}>
          <button
            type="button"
            aria-label={`La quiero: ${t.title}`}
            aria-pressed={t.inWishlist}
            onClick={() => wish.mutate({ id: t.deezerId, title: t.title, want: !t.inWishlist })}
            className={`flex shrink-0 items-center gap-1.5 rounded-full px-3 py-1.5 text-sm font-semibold transition ${
              t.inWishlist ? 'bg-lilac/15 text-lilac' : 'text-haze ring-1 ring-fog/25 hover:text-fog hover:ring-fog/60'
            }`}
          >
            {t.inWishlist ? <Check className="size-4" aria-hidden /> : <Plus className="size-4" aria-hidden />}
            <span className="hidden sm:inline">{t.inWishlist ? 'Apuntada' : 'La quiero'}</span>
          </button>
        </Row>
      ))}
    </ul>
  );
}

const STATUS: Record<WishStatus, { label: string; className: string }> = {
  pending: { label: 'Pendiente', className: 'bg-fog/10 text-haze' },
  downloaded: { label: 'Descargada', className: 'bg-lilac/15 text-lilac' },
  failed: { label: 'No encontrada', className: 'bg-orchid/15 text-pink-200' },
};

/** Canciones de la lista de deseos: fragmento, estado y quitar. */
export function WishlistList({ items }: { items: WishlistItem[] }) {
  const wish = useWish();
  return (
    <ul aria-label="Canciones deseadas" className="flex flex-col">
      {items.map((w) => (
        <Row key={w.deezerTrackId} id={w.deezerTrackId} title={w.title} line={w.album ? `${w.artist}, ${w.album}` : w.artist} durationMs={w.durationMs}>
          <span className={`shrink-0 rounded-full px-2.5 py-1 text-xs font-semibold ${STATUS[w.status].className}`}>{STATUS[w.status].label}</span>
          <button
            type="button"
            aria-label={`Quitar ${w.title} de la lista de deseos`}
            onClick={() => wish.mutate({ id: w.deezerTrackId, title: w.title, want: false })}
            className="grid size-8 shrink-0 place-items-center rounded-full text-haze transition hover:bg-fog/10 hover:text-fog"
          >
            <X className="size-4" aria-hidden />
          </button>
        </Row>
      ))}
    </ul>
  );
}
