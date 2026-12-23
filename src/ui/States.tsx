export function Loading() {
  return (
    <p className="py-8 text-haze" role="status">
      Cargando…
    </p>
  );
}

export function Problem({ error }: { error: Error }) {
  return (
    <p role="alert" className="rounded-xl bg-orchid/10 px-4 py-3 text-pink-200">
      {error.message}
    </p>
  );
}
