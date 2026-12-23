import { Equalizer } from '../library/TrackList.tsx';
import { alertClass } from './Field.tsx';

/** Cargando: las barras del ecualizador moviéndose, y el texto para lectores de pantalla. */
export function Loading() {
  return (
    <p className="flex items-center gap-3 py-10 text-haze" role="status">
      <Equalizer playing />
      Cargando…
    </p>
  );
}

export function Problem({ error }: { error: Error }) {
  return (
    <p role="alert" className={alertClass}>
      {error.message}
    </p>
  );
}
