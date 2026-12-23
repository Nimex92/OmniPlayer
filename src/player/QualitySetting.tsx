import { usePlayer, type Quality } from './store.ts';

const OPTIONS: { value: Quality; label: string; hint: string }[] = [
  { value: 'auto', label: 'Automática', hint: 'Original en casa, ligera fuera' },
  { value: 'original', label: 'Original', hint: 'El archivo tal cual (FLAC gasta más datos)' },
  { value: 'light', label: 'Ahorro de datos', hint: 'Siempre la versión ligera' },
];

/** Calidad del sonido en este dispositivo: tres pastillas (son botones de opción) y la explicación de la elegida. */
export function QualitySetting() {
  const quality = usePlayer((s) => s.quality);
  const setQuality = usePlayer((s) => s.setQuality);
  const hint = OPTIONS.find((o) => o.value === quality)?.hint;
  return (
    <fieldset className="w-full rounded-lg bg-black/25 p-4">
      <legend className="float-left mb-3 w-full text-sm font-bold">Calidad en este dispositivo</legend>
      <div className="clear-both flex flex-wrap gap-2">
        {OPTIONS.map((o) => (
          <label key={o.value} className="relative cursor-pointer">
            <input type="radio" name="quality" value={o.value} checked={quality === o.value} onChange={() => setQuality(o.value)} className="peer sr-only" />
            <span className="block rounded-full bg-fog/10 px-3 py-1.5 text-sm font-medium transition-colors peer-checked:bg-fog peer-checked:text-ink peer-focus-visible:outline-2 peer-focus-visible:outline-offset-2 peer-focus-visible:outline-orchid hover:bg-fog/20">
              {o.label}
            </span>
          </label>
        ))}
      </div>
      <p className="mt-3 text-xs text-fog/70">{hint}. Se aplica desde la siguiente canción.</p>
    </fieldset>
  );
}
