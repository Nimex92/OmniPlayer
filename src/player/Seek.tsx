import { usePlayer } from './store.ts';
import { formatTime } from '../ui/format.ts';

/** Barra para moverse por la canción: con los tiempos debajo, o a los lados (inline, barra de escritorio). */
export function Seek({ inline = false }: { inline?: boolean }) {
  const pos = usePlayer((s) => s.positionMs);
  const dur = usePlayer((s) => s.durationMs);
  const seek = usePlayer((s) => s.seek);
  const pct = dur > 0 ? Math.min(100, (pos / dur) * 100) : 0;
  const input = (
      <input
        type="range"
        aria-label="Posición"
        aria-valuetext={`${formatTime(pos)} de ${formatTime(dur)}`}
        min={0}
        max={Math.max(dur, 1)}
        step={1000}
        value={Math.min(pos, dur)}
        onChange={(e) => seek(Number(e.target.value))}
        className={`seek w-full ${inline ? 'seek-quiet' : ''}`}
        style={{ '--pct': `${pct}%` } as React.CSSProperties}
      />
  );
  if (inline) {
    return (
      <div className="flex w-full items-center gap-2 text-xs text-haze tabular-nums">
        <span className="w-10 text-right">{formatTime(pos)}</span>
        {input}
        <span className="w-10">{formatTime(dur)}</span>
      </div>
    );
  }
  return (
    <div className="w-full">
      {input}
      <div className="mt-1 flex justify-between text-xs tabular-nums text-haze">
        <span>{formatTime(pos)}</span>
        <span>{formatTime(dur)}</span>
      </div>
    </div>
  );
}
