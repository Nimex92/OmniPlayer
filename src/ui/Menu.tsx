import { useEffect, useId, useLayoutEffect, useRef, useState, type ComponentType, type ReactNode } from 'react';
import { createPortal } from 'react-dom';
import { ChevronLeft, ChevronRight } from 'lucide-react';

export interface MenuItem {
  label: string;
  icon?: ComponentType<{ className?: string }>;
  /** Acción al elegirla; el menú se cierra solo. */
  onSelect?: () => void | Promise<void>;
  /** En vez de acción, otra lista de opciones en el mismo menú (por ejemplo, las listas para «Añadir a lista»). */
  submenu?: () => MenuItem[];
  danger?: boolean;
  disabled?: boolean;
}

/**
 * Menú desplegable de opciones (el «⋯» de canciones, álbumes y listas). Se pinta encima de todo, junto al botón,
 * y se cierra al elegir, al pulsar fuera, con Escape o al desplazar la página. Con el teclado: flechas, Inicio y Fin.
 */
export function Menu({ label, items, children, className = '' }: { label: string; items: () => MenuItem[]; children: ReactNode; className?: string }) {
  const [open, setOpen] = useState(false);
  const [stack, setStack] = useState<{ title: string; items: MenuItem[] }[]>([]);
  const [pos, setPos] = useState<{ top: number; left: number } | null>(null);
  const trigger = useRef<HTMLButtonElement>(null);
  const menu = useRef<HTMLDivElement>(null);
  const id = useId();

  const close = (refocus = true) => {
    setOpen(false);
    setStack([]);
    setPos(null);
    if (refocus) trigger.current?.focus();
  };
  const current = stack.at(-1)?.items ?? (open ? items() : []);

  // Colocación: debajo del botón y alineado a su derecha; si no cabe, encima. Siempre dentro de la ventana.
  useLayoutEffect(() => {
    if (!open || !trigger.current || !menu.current) return;
    const b = trigger.current.getBoundingClientRect();
    const m = menu.current.getBoundingClientRect();
    const left = Math.min(Math.max(8, b.right - m.width), window.innerWidth - m.width - 8);
    const below = b.bottom + 4;
    const top = below + m.height > window.innerHeight - 8 ? Math.max(8, b.top - m.height - 4) : below;
    setPos({ top, left });
    menu.current.querySelector<HTMLElement>('[role="menuitem"]:not([aria-disabled="true"])')?.focus();
  }, [open, stack]);

  useEffect(() => {
    if (!open) return;
    const outside = (e: PointerEvent) => {
      if (!menu.current?.contains(e.target as Node) && !trigger.current?.contains(e.target as Node)) close(false);
    };
    const away = () => close(false);
    document.addEventListener('pointerdown', outside);
    window.addEventListener('resize', away);
    // El desplazamiento que nace dentro del propio menú (listas largas) no lo cierra.
    const scroll = (e: Event) => !menu.current?.contains(e.target as Node) && close(false);
    window.addEventListener('scroll', scroll, true);
    return () => {
      document.removeEventListener('pointerdown', outside);
      window.removeEventListener('resize', away);
      window.removeEventListener('scroll', scroll, true);
    };
  }, [open]);

  const onKey = (e: React.KeyboardEvent) => {
    const all = [...(menu.current?.querySelectorAll<HTMLElement>('[role="menuitem"]:not([aria-disabled="true"])') ?? [])];
    const i = all.indexOf(document.activeElement as HTMLElement);
    const go = (n: number) => all[(n + all.length) % all.length]?.focus();
    if (e.key === 'ArrowDown') go(i + 1);
    else if (e.key === 'ArrowUp') go(i - 1);
    else if (e.key === 'Home') go(0);
    else if (e.key === 'End') go(all.length - 1);
    else if (e.key === 'Escape') close();
    else if (e.key === 'ArrowLeft' && stack.length) setStack((s) => s.slice(0, -1));
    else if (e.key === 'Tab') close(false);
    else return;
    e.preventDefault();
  };

  const choose = async (item: MenuItem) => {
    if (item.disabled) return;
    if (item.submenu) return setStack((s) => [...s, { title: item.label, items: item.submenu!() }]);
    close();
    await item.onSelect?.();
  };

  const itemClass = 'flex w-full items-center gap-3 rounded-sm px-3 py-2.5 text-left text-sm outline-none hover:bg-fog/10 focus-visible:bg-fog/10';
  return (
    <>
      <button
        ref={trigger}
        type="button"
        aria-label={label}
        aria-haspopup="menu"
        aria-expanded={open}
        aria-controls={open ? id : undefined}
        onClick={(e) => {
          e.stopPropagation();
          if (open) close();
          else setOpen(true);
        }}
        className={className}
      >
        {children}
      </button>
      {open &&
        createPortal(
          <div
            ref={menu}
            id={id}
            role="menu"
            aria-label={stack.at(-1)?.title ?? label}
            onKeyDown={onKey}
            style={{ top: pos?.top ?? -9999, left: pos?.left ?? -9999 }}
            className="fixed z-[60] max-h-[min(70vh,28rem)] w-64 overflow-y-auto rounded-md bg-plum-3 p-1 text-fog shadow-2xl shadow-black/60 ring-1 ring-line"
          >
            {stack.length > 0 && (
              <button type="button" role="menuitem" onClick={() => setStack((s) => s.slice(0, -1))} className={`${itemClass} text-haze`}>
                <ChevronLeft className="size-4" aria-hidden /> {stack.at(-1)!.title}
              </button>
            )}
            {current.map((item, i) => {
              const Icon = item.icon;
              return (
                <button
                  key={`${i}-${item.label}`}
                  type="button"
                  role="menuitem"
                  aria-disabled={item.disabled || undefined}
                  aria-haspopup={item.submenu ? 'menu' : undefined}
                  onClick={() => void choose(item)}
                  onKeyDown={(e) => e.key === 'ArrowRight' && item.submenu && (e.preventDefault(), void choose(item))}
                  className={`${itemClass} ${item.danger ? 'text-pink-200' : ''} ${item.disabled ? 'cursor-default opacity-50' : ''}`}
                >
                  {Icon && <Icon className="size-4 shrink-0 text-haze" />}
                  <span className="min-w-0 flex-1 truncate">{item.label}</span>
                  {item.submenu && <ChevronRight className="size-4 text-haze" aria-hidden />}
                </button>
              );
            })}
          </div>,
          document.body,
        )}
    </>
  );
}
