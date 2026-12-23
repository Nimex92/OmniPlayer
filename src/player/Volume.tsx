import type { CSSProperties } from 'react';
import { Volume, Volume1, Volume2, VolumeX } from 'lucide-react';
import { usePlayer } from './store.ts';

/** Volumen: botón de silencio y barra. Solo en escritorio (en el móvil manda el botón del teléfono). */
export function VolumeControl() {
  const volume = usePlayer((s) => s.volume);
  const muted = usePlayer((s) => s.muted);
  const setVolume = usePlayer((s) => s.setVolume);
  const toggleMute = usePlayer((s) => s.toggleMute);
  const shown = muted ? 0 : volume;
  const Icon = shown === 0 ? VolumeX : shown < 0.34 ? Volume : shown < 0.67 ? Volume1 : Volume2;
  return (
    <div className="flex w-36 items-center gap-1">
      <button type="button" onClick={toggleMute} aria-label={muted ? 'Quitar silencio' : 'Silenciar'} className="grid size-8 shrink-0 place-items-center text-haze hover:text-fog">
        <Icon className="size-5" aria-hidden />
      </button>
      <input
        type="range"
        aria-label="Volumen"
        min={0}
        max={1}
        step={0.01}
        value={shown}
        onChange={(e) => setVolume(Number(e.target.value))}
        className="seek seek-quiet w-full"
        style={{ '--pct': `${shown * 100}%` } as CSSProperties}
      />
    </div>
  );
}
