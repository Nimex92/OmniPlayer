export function Logo({ className = 'size-9' }: { className?: string }) {
  return <img src="/logo-96.png" alt="" className={className} />;
}

/** Cabecera de las pantallas de acceso: el logo y el nombre. */
export function BrandHeader({ subtitle }: { subtitle: string }) {
  return (
    <div className="mb-8 flex flex-col items-center gap-3 text-center">
      <Logo className="size-16" />
      <h1 className="text-3xl font-bold">OmniPlayer</h1>
      <p className="text-haze">{subtitle}</p>
    </div>
  );
}

/**
 * Pantallas de acceso: el degradado violeta de las cabeceras arriba y, en escritorio, el formulario
 * en una tarjeta del mismo tono que los paneles de la app.
 */
export function AuthShell({ children }: { children: React.ReactNode }) {
  return (
    <div className="min-h-dvh bg-[linear-gradient(180deg,color-mix(in_oklab,var(--color-violet)_38%,var(--color-ink))_0%,var(--color-ink)_70%)] md:flex md:items-center md:px-6 md:py-10">
      <main className="mx-auto flex min-h-dvh max-w-sm flex-col justify-center px-6 py-12 md:min-h-0 md:w-full md:max-w-lg md:rounded-lg md:bg-plum md:px-20 md:py-14 md:shadow-[0_24px_80px_rgb(0_0_0/0.45)]">
        {children}
      </main>
    </div>
  );
}
