import { Pause, Play, Repeat, Repeat1, Shuffle, SkipBack, SkipForward } from 'lucide-react';
import { usePlayer } from './store.ts';

const iconBtn = 'grid place-items-center rounded-full transition hover:scale-105 disabled:opacity-40';

const PLAY_STYLES = {
  // Reproductor a pantalla completa: círculo grande con el degradado de la marca.
  lg: { button: 'bg-brand size-18 text-white shadow-lg shadow-violet/30', icon: 'size-8' },
  // Barra de escritorio: círculo claro pequeño.
  bar: { button: 'size-9 bg-fog text-ink hover:scale-105', icon: 'size-4' },
  // Minirreproductor del móvil: solo el icono.
  plain: { button: 'size-10 text-fog', icon: 'size-6' },
};

export function PlayPause({ size = 'bar' }: { size?: keyof typeof PLAY_STYLES }) {
  const isPlaying = usePlayer((s) => s.isPlaying);
  const toggle = usePlayer((s) => s.toggle);
  const st = PLAY_STYLES[size];
  return (
    <button type="button" onClick={toggle} aria-label={isPlaying ? 'Pausar' : 'Reproducir'} className={`grid place-items-center rounded-full transition ${st.button}`}>
      {isPlaying ? <Pause className={`${st.icon} fill-current`} aria-hidden /> : <Play className={`${st.icon} translate-x-px fill-current`} aria-hidden />}
    </button>
  );
}

export function Prev({ className = 'size-11 text-fog' }: { className?: string }) {
  const prev = usePlayer((s) => s.prev);
  return (
    <button type="button" onClick={prev} aria-label="Anterior" className={`${iconBtn} ${className}`}>
      <SkipBack className="size-[55%] fill-current" aria-hidden />
    </button>
  );
}

export function Next({ className = 'size-11 text-fog' }: { className?: string }) {
  const next = usePlayer((s) => s.next);
  return (
    <button type="button" onClick={next} aria-label="Siguiente" className={`${iconBtn} ${className}`}>
      <SkipForward className="size-[55%] fill-current" aria-hidden />
    </button>
  );
}

export function ShuffleButton({ className = 'size-11' }: { className?: string }) {
  const on = usePlayer((s) => s.queue?.shuffle ?? false);
  const toggle = usePlayer((s) => s.toggleShuffle);
  return (
    <button type="button" onClick={toggle} aria-label="Aleatorio" aria-pressed={on} className={`${iconBtn} ${className} ${on ? 'text-lilac' : 'text-haze hover:text-fog'}`}>
      <Shuffle className="size-5" aria-hidden />
    </button>
  );
}

export function RepeatButton({ className = 'size-11' }: { className?: string }) {
  const mode = usePlayer((s) => s.queue?.repeat ?? 'off');
  const cycle = usePlayer((s) => s.cycleRepeat);
  const label = { off: 'Repetir: no', all: 'Repetir: todo', one: 'Repetir: esta canción' }[mode];
  return (
    <button type="button" onClick={cycle} aria-label={label} className={`${iconBtn} ${className} ${mode === 'off' ? 'text-haze hover:text-fog' : 'text-lilac'}`}>
      {mode === 'one' ? <Repeat1 className="size-5" aria-hidden /> : <Repeat className="size-5" aria-hidden />}
    </button>
  );
}
