import { useEffect } from 'react';
import { create } from 'zustand';

/** Avisos cortos («Añadida a …») abajo en el centro, encima del reproductor. Uno cada vez. */
const useToastStore = create<{ message: string | null; id: number }>(() => ({ message: null, id: 0 }));

export const toast = (message: string) => useToastStore.setState((s) => ({ message, id: s.id + 1 }));

export function Toaster() {
  const { message, id } = useToastStore();
  useEffect(() => {
    if (!message) return;
    const t = setTimeout(() => useToastStore.setState({ message: null }), 3000);
    return () => clearTimeout(t);
  }, [message, id]);
  return (
    <div aria-live="polite" className="pointer-events-none fixed inset-x-0 bottom-[calc(9rem+env(safe-area-inset-bottom))] z-50 flex justify-center px-4 md:bottom-28">
      {message && (
        <p key={id} role="status" className="rounded-md bg-fog px-4 py-2.5 text-sm font-semibold text-ink shadow-xl shadow-black/40">
          {message}
        </p>
      )}
    </div>
  );
}
