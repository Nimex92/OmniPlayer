import { useEffect, useRef, useState } from 'react';
import { useLocation, useNavigate, useSearchParams } from 'react-router-dom';
import { Search, X } from 'lucide-react';

/**
 * Buscador ligado a la URL (/buscar?q=…): escribir desde cualquier página lleva a la búsqueda.
 * Busca 250 ms después de la última tecla. `focusOnSearch`: se enfoca al entrar en /buscar.
 */
export function SearchBox({ className = '', focusOnSearch = false }: { className?: string; focusOnSearch?: boolean }) {
  const [params] = useSearchParams();
  const { pathname } = useLocation();
  const navigate = useNavigate();
  const onSearch = pathname === '/buscar';
  const urlQ = onSearch ? (params.get('q') ?? '') : '';
  const [text, setText] = useState(urlQ);
  const input = useRef<HTMLInputElement>(null);

  // Si la URL cambia por otro lado (atrás, otro buscador), se refleja aquí.
  useEffect(() => setText(urlQ), [urlQ]);

  useEffect(() => {
    if (focusOnSearch && onSearch) input.current?.focus();
  }, [focusOnSearch, onSearch]);

  useEffect(() => {
    const q = text.trim();
    if (q === urlQ.trim()) return;
    const t = setTimeout(() => navigate(q ? `/buscar?q=${encodeURIComponent(q)}` : '/buscar', { replace: onSearch }), 250);
    return () => clearTimeout(t);
  }, [text, urlQ, onSearch, navigate]);

  return (
    <div className={`relative ${className}`}>
      <Search className="pointer-events-none absolute top-1/2 left-4 size-5 -translate-y-1/2 text-haze" aria-hidden />
      <input
        ref={input}
        type="search"
        aria-label="Buscar"
        placeholder="¿Qué quieres escuchar?"
        value={text}
        onChange={(e) => setText(e.target.value)}
        className="w-full rounded-full border border-transparent bg-plum-2 py-3 pr-11 pl-12 text-fog transition-colors placeholder:text-haze hover:border-line hover:bg-plum-3 focus:border-fog/80 focus:outline-none [&::-webkit-search-cancel-button]:hidden"
      />
      {text && (
        <button type="button" onClick={() => setText('')} aria-label="Borrar búsqueda" className="absolute top-1/2 right-3 grid size-7 -translate-y-1/2 place-items-center text-haze hover:text-fog">
          <X className="size-5" aria-hidden />
        </button>
      )}
    </div>
  );
}
