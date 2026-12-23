import type { CSSProperties, ReactNode } from 'react';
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
export function PlayActions({ label, onPlay, onShuffle }: { label: string; onPlay: () => void; onShuffle: () => void }) {
  return (
    <div className="flex items-center gap-5 py-6">
      <button
        type="button"
        onClick={onPlay}
        aria-label={label}
        className="bg-brand grid size-14 place-items-center rounded-full text-white shadow-lg shadow-black/40 transition hover:scale-105 active:scale-95"
      >
        <Play className="size-6 translate-x-px fill-current" aria-hidden />
      </button>
      <button type="button" onClick={onShuffle} aria-label="Aleatorio" className="grid size-11 place-items-center rounded-full text-haze transition hover:scale-105 hover:text-fog">
        <Shuffle className="size-7" aria-hidden />
      </button>
    </div>
  );
}
