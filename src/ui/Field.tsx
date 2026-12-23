import { useId, type InputHTMLAttributes } from 'react';

/** Campo de texto o desplegable: esquinas pequeñas como las tarjetas; al enfocar, el borde se aclara. */
export const inputClass =
  'rounded-md border border-line bg-plum-2 px-4 py-3 text-fog placeholder:text-haze/60 transition-colors hover:border-haze/60 focus:border-fog/80 focus:outline-none';
/** Botón secundario: pastilla con borde que se aclara y crece un poco al pasar el ratón. */
export const secondaryButton =
  'inline-flex items-center justify-center gap-2 rounded-full border border-haze/50 font-semibold text-fog transition hover:scale-[1.03] hover:border-fog disabled:pointer-events-none disabled:opacity-50';
/** Igual que el secundario pero para acciones que borran o quitan algo. */
export const dangerButton =
  'inline-flex items-center justify-center gap-2 rounded-full border border-orchid/60 font-semibold text-pink-200 transition hover:scale-[1.03] hover:border-pink-200 disabled:pointer-events-none disabled:opacity-50';
/** Tamaños de esos botones (van aparte para que no se pisen con los de cada sitio). */
export const btnMd = 'px-5 py-2';
export const btnSm = 'px-4 py-1.5 text-sm';
/** Aviso de error. */
export const alertClass = 'rounded-md border-l-4 border-orchid bg-orchid/10 px-4 py-3 text-pink-100';

export function Field({ label, ...props }: { label: string } & InputHTMLAttributes<HTMLInputElement>) {
  const id = useId();
  return (
    <div className="flex flex-col gap-1.5">
      <label htmlFor={id} className="text-sm font-medium text-haze">
        {label}
      </label>
      <input
        id={id}
        className={inputClass}
        {...props}
      />
    </div>
  );
}

export function PrimaryButton({ children, ...props }: React.ButtonHTMLAttributes<HTMLButtonElement>) {
  return (
    <button
      className="bg-brand rounded-full px-6 py-3 font-semibold text-white shadow-lg shadow-violet/25 transition hover:scale-[1.02] active:scale-[0.98] disabled:pointer-events-none disabled:opacity-50"
      {...props}
    >
      {children}
    </button>
  );
}

export function ErrorText({ children }: { children: React.ReactNode }) {
  if (!children) return null;
  return (
    <p role="alert" className={`${alertClass} text-sm`}>
      {children}
    </p>
  );
}

/** Pastilla de filtro u orden (la elegida va en claro). */
export function Chip({ pressed, onClick, children }: { pressed: boolean; onClick: () => void; children: React.ReactNode }) {
  return (
    <button
      type="button"
      aria-pressed={pressed}
      onClick={onClick}
      className={`rounded-full px-3 py-1.5 text-sm font-medium transition-colors ${pressed ? 'bg-fog text-ink' : 'bg-plum-2 text-fog hover:bg-plum-3'}`}
    >
      {children}
    </button>
  );
}
