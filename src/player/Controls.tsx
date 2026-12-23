import { Pause, Play, Repeat, Repeat1, Shuffle, SkipBack, SkipForward } from 'lucide-react';
import { usePlayer } from './store.ts';

const iconBtn = 'grid place-items-center rounded-full text-fog hover:bg-plum-2 disabled:opacity-40';

export function PlayPause({ size = 'md' }: { size?: 'md' | 'lg' }) {
  const isPlaying = usePlayer((s) => s.isPlaying);
  const toggle = usePlayer((s) => s.toggle);
  const big = size === 'lg';
  return (
    <button
      type="button"
      onClick={toggle}
      aria-label={isPlaying ? 'Pausar' : 'Reproducir'}
      className={`bg-brand grid place-items-center rounded-full text-white shadow-lg shadow-violet/30 ${big ? 'size-18' : 'size-11'}`}
    >
      {isPlaying ? <Pause className={`${big ? 'size-8' : 'size-5'} fill-current`} aria-hidden /> : <Play className={`${big ? 'size-8' : 'size-5'} translate-x-px fill-current`} aria-hidden />}
    </button>
  );
}

export function Prev({ className = 'size-11' }: { className?: string }) {
  const prev = usePlayer((s) => s.prev);
  return (
    <button type="button" onClick={prev} aria-label="Anterior" className={`${iconBtn} ${className}`}>
      <SkipBack className="size-6 fill-current" aria-hidden />
    </button>
  );
}

export function Next({ className = 'size-11' }: { className?: string }) {
  const next = usePlayer((s) => s.next);
  return (
    <button type="button" onClick={next} aria-label="Siguiente" className={`${iconBtn} ${className}`}>
      <SkipForward className="size-6 fill-current" aria-hidden />
    </button>
  );
}

export function ShuffleButton() {
  const on = usePlayer((s) => s.queue?.shuffle ?? false);
  const toggle = usePlayer((s) => s.toggleShuffle);
  return (
    <button type="button" onClick={toggle} aria-label="Aleatorio" aria-pressed={on} className={`${iconBtn} size-11 ${on ? 'text-orchid' : 'text-haze'}`}>
      <Shuffle className="size-5" aria-hidden />
    </button>
  );
}

export function RepeatButton() {
  const mode = usePlayer((s) => s.queue?.repeat ?? 'off');
  const cycle = usePlayer((s) => s.cycleRepeat);
  const label = { off: 'Repetir: no', all: 'Repetir: todo', one: 'Repetir: esta canción' }[mode];
  return (
    <button type="button" onClick={cycle} aria-label={label} className={`${iconBtn} size-11 ${mode === 'off' ? 'text-haze' : 'text-orchid'}`}>
      {mode === 'one' ? <Repeat1 className="size-5" aria-hidden /> : <Repeat className="size-5" aria-hidden />}
    </button>
  );
}
