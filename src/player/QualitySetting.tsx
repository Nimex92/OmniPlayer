import { usePlayer, type Quality } from './store.ts';

const OPTIONS: { value: Quality; label: string; hint: string }[] = [
  { value: 'auto', label: 'Automática', hint: 'Original en casa, ligera fuera' },
  { value: 'original', label: 'Original', hint: 'El archivo tal cual (FLAC gasta más datos)' },
  { value: 'light', label: 'Ahorro de datos', hint: 'Siempre la versión ligera' },
];

export function QualitySetting() {
  const quality = usePlayer((s) => s.quality);
  const setQuality = usePlayer((s) => s.setQuality);
  return (
    <fieldset className="w-full">
      <legend className="mb-2 text-sm font-semibold text-haze">Calidad en este dispositivo</legend>
      <div className="flex flex-col gap-1">
        {OPTIONS.map((o) => (
          <label key={o.value} className={`flex cursor-pointer items-center gap-3 rounded-xl px-3 py-2 ${quality === o.value ? 'bg-plum-2' : 'hover:bg-plum'}`}>
            <input type="radio" name="quality" value={o.value} checked={quality === o.value} onChange={() => setQuality(o.value)} className="accent-orchid" />
            <span>
              <span className="block font-medium">{o.label}</span>
              <span className="block text-xs text-haze">{o.hint}</span>
            </span>
          </label>
        ))}
      </div>
      <p className="mt-2 text-xs text-haze">Se aplica desde la siguiente canción.</p>
    </fieldset>
  );
}
