import { useEffect, useState, type CSSProperties, type ReactNode, type RefObject } from 'react';
import { Play, Shuffle } from 'lucide-react';

/** Cabecera teñida con el color de la portada, que se funde con el fondo al bajar. Ocupa todo el ancho del panel. */
export function Wash({ color, children }: { color: string; children: ReactNode }) {
  return (
    <div className="wash -mx-5 -mt-6 px-5 pt-6 md:-mx-6 md:px-6 md:pt-16" style={{ '--wash': color } as CSSProperties}>
      {children}
    </div>
  );
}

/** Fila de acciones bajo la cabecera: reproducir (círculo grande) y aleatorio. */
export function PlayActions({
  label,
  onPlay,
  onShuffle,
  ref,
  children,
  disabled = false,
}: {
  label: string;
  onPlay: () => void;
  onShuffle: () => void;
  ref?: RefObject<HTMLDivElement | null>;
  /** Más botones a la derecha (el «⋯»). */
  children?: ReactNode;
  disabled?: boolean;
}) {
  return (
    <div ref={ref} className="flex items-center gap-5 py-6">
      <button
        type="button"
        onClick={onPlay}
        aria-label={label}
        disabled={disabled}
        className="bg-brand grid size-14 disabled:pointer-events-none disabled:opacity-40 place-items-center rounded-full text-white shadow-lg shadow-black/40 transition hover:scale-105 active:scale-95"
      >
        <Play className="size-6 translate-x-px fill-current" aria-hidden />
      </button>
      <button type="button" onClick={onShuffle} aria-label="Aleatorio" disabled={disabled} className="disabled:opacity-40 grid size-11 place-items-center rounded-full text-haze transition hover:scale-105 hover:text-fog">
        <Shuffle className="size-7" aria-hidden />
      </button>
      {children}
    </div>
  );
}

/**
 * Escritorio: al bajar y perder de vista los botones de reproducir (`watch`), aparece arriba una franja fija
 * con ▶ y el nombre, teñida con el color de la portada. Va la primera dentro de la página y no ocupa sitio:
 * su margen inferior (−4rem) se funde con el −1.5rem de la cabecera que la sigue, y gana el mayor.
 */
export function StickyHead({ color, title, label, onPlay, watch }: { color: string; title: string; label: string; onPlay: () => void; watch: RefObject<HTMLElement | null> }) {
  const [shown, setShown] = useState(false);
  useEffect(() => {
    const el = watch.current;
    if (!el) return;
    const io = new IntersectionObserver(([e]) => setShown(!!e && !e.isIntersecting && e.boundingClientRect.top < (e.rootBounds?.top ?? 0)), {
      root: el.closest('[data-scroll]'),
      rootMargin: '-64px 0px 0px 0px',
    });
    io.observe(el);
    return () => io.disconnect();
  }, [watch]);
  return (
    <div
      data-testid="sticky-head"
      data-shown={shown}
      inert={!shown}
      className={`sticky top-0 z-10 -mx-6 -mt-6 -mb-16 hidden h-16 items-center gap-3 px-6 transition-opacity duration-200 md:flex ${shown ? 'opacity-100' : 'pointer-events-none opacity-0'}`}
      style={{ background: `color-mix(in oklab, ${color} 55%, var(--color-plum))` }}
    >
      <button type="button" onClick={onPlay} aria-label={label} className="bg-brand grid size-11 place-items-center rounded-full text-white transition hover:scale-105">
        <Play className="size-5 translate-x-px fill-current" aria-hidden />
      </button>
      <span className="truncate font-display text-2xl font-bold">{title}</span>
    </div>
  );
}
