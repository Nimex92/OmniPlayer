import { useVideoSetting } from './videoSetting.ts';

/** Interruptor «Videoclips» de este dispositivo, junto a la calidad. */
export function VideoSetting() {
  const on = useVideoSetting((s) => s.on);
  const set = useVideoSetting((s) => s.set);
  return (
    <label className="flex w-full cursor-pointer items-center gap-4 rounded-lg bg-black/25 p-4">
      <span className="min-w-0 flex-1">
        <span className="block text-sm font-bold">Videoclips</span>
        <span className="block text-xs text-fog/70">Si la canción lo tiene, se ve aquí en vez de la portada. Gasta datos solo con esta pantalla abierta.</span>
      </span>
      <input type="checkbox" role="switch" checked={on} onChange={(e) => set(e.target.checked)} className="peer sr-only" />
      <span
        aria-hidden
        className="relative h-6 w-11 shrink-0 rounded-full bg-fog/20 transition-colors peer-checked:bg-orchid peer-focus-visible:outline-2 peer-focus-visible:outline-offset-2 peer-focus-visible:outline-orchid after:absolute after:top-0.5 after:left-0.5 after:size-5 after:rounded-full after:bg-fog after:transition-transform peer-checked:after:translate-x-5"
      />
    </label>
  );
}
