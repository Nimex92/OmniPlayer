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
