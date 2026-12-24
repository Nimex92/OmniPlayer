import { useEffect, useId, useLayoutEffect, useRef, useState, type FormEvent } from 'react';
import { createPortal } from 'react-dom';
import { Laptop, Smartphone, Speaker, Volume2 } from 'lucide-react';
import type { DeviceInfo } from '../api/devices.ts';
import { useDevices } from './devices.ts';
import { usePlayer } from './store.ts';
import { ErrorText, inputClass } from '../ui/Field.tsx';

/**
 * Botón «Dispositivos» y su selector: los equipos de la cuenta conectados ahora, el que suena marcado en lila.
 * Pulsar otro le pasa la música; el propio se puede renombrar. Solo se ve con el canal abierto.
 * `withLabel`: con el texto al lado del icono (en el reproductor ampliado).
 */
export function DevicesButton({ className = 'size-8', withLabel = false }: { className?: string; withLabel?: boolean }) {
  const status = useDevices((s) => s.status);
  const elsewhere = usePlayer((s) => !!s.remote);
  const [open, setOpen] = useState(false);
  const trigger = useRef<HTMLButtonElement>(null);
  const id = useId();

  if (status !== 'open') return null;
  const close = (refocus = true) => {
    setOpen(false);
    if (refocus) trigger.current?.focus();
  };
  const tone = elsewhere ? 'text-lilac' : 'text-haze hover:text-fog';
  return (
    <>
      <button
        ref={trigger}
        type="button"
        aria-label="Dispositivos"
        aria-haspopup="dialog"
        aria-expanded={open}
        aria-controls={open ? id : undefined}
        onClick={() => (open ? close() : setOpen(true))}
        className={
          withLabel
            ? `inline-flex items-center gap-2 rounded-full bg-black/25 px-4 py-2 text-sm font-semibold transition hover:bg-black/35 ${elsewhere ? 'text-lilac' : 'text-fog'} ${className}`
            : `grid shrink-0 place-items-center rounded-full transition hover:scale-105 ${tone} ${className}`
        }
      >
        <Speaker className={withLabel ? 'size-4' : 'size-[55%]'} aria-hidden />
        {withLabel && 'Dispositivos'}
      </button>
      {open && <DevicesPanel id={id} trigger={trigger} onClose={close} />}
    </>
  );
}

function DevicesPanel({ id, trigger, onClose }: { id: string; trigger: React.RefObject<HTMLButtonElement | null>; onClose: (refocus?: boolean) => void }) {
  const { selfId, devices, activeId, transfer } = useDevices();
  const [editing, setEditing] = useState(false);
  const [pos, setPos] = useState<{ top: number; left: number } | null>(null);
  const panel = useRef<HTMLDivElement>(null);
  const titleId = useId();

  // Junto al botón, alineado a su derecha: encima si no cabe debajo. Siempre dentro de la ventana.
  useLayoutEffect(() => {
    if (!trigger.current || !panel.current) return;
    const b = trigger.current.getBoundingClientRect();
    const p = panel.current.getBoundingClientRect();
    const left = Math.min(Math.max(8, b.right - p.width), window.innerWidth - p.width - 8);
    const below = b.bottom + 6;
    const top = below + p.height > window.innerHeight - 8 ? Math.max(8, b.top - p.height - 6) : below;
    setPos({ top, left });
  }, [trigger, editing, devices.length]);

  const closeRef = useRef(onClose);
  closeRef.current = onClose;
  useEffect(() => {
    panel.current?.querySelector<HTMLElement>('button')?.focus();
    const outside = (e: PointerEvent) => {
      if (!panel.current?.contains(e.target as Node) && !trigger.current?.contains(e.target as Node)) closeRef.current(false);
    };
    const away = () => closeRef.current(false);
    document.addEventListener('pointerdown', outside);
    window.addEventListener('resize', away);
    return () => {
      document.removeEventListener('pointerdown', outside);
      window.removeEventListener('resize', away);
    };
  }, [trigger]);

  const choose = (d: DeviceInfo) => {
    if (d.id !== activeId) transfer(d.id);
    onClose();
  };

  // Dentro del reproductor ampliado (un <dialog> modal) el panel tiene que ir dentro de él para poder usarse.
  const host = trigger.current?.closest('dialog') ?? document.body;
  return createPortal(
    <div
      ref={panel}
      id={id}
      role="dialog"
      aria-label="Dispositivos"
      onKeyDown={(e) => {
        if (e.key !== 'Escape') return;
        e.preventDefault();
        e.stopPropagation(); // que no cierre también el reproductor ampliado
        onClose();
      }}
      style={{ top: pos?.top ?? -9999, left: pos?.left ?? -9999 }}
      className="fixed z-[60] w-[min(20rem,calc(100vw-1rem))] rounded-md bg-plum-3 p-1 text-fog shadow-2xl shadow-black/60 ring-1 ring-line"
    >
      <h2 id={titleId} className="px-3 pt-2.5 pb-1.5 text-base font-bold">
        Dispositivos
      </h2>
      <ul aria-labelledby={titleId} className="flex flex-col">
        {devices.map((d) => {
          const self = d.id === selfId;
          if (self && editing) {
            return (
              <li key={d.id}>
                <RenameForm initial={d.name} onDone={() => setEditing(false)} />
              </li>
            );
          }
          const active = d.id === activeId;
          const Icon = d.kind === 'phone' ? Smartphone : Laptop;
          return (
            <li key={d.id} className="flex items-center rounded-sm hover:bg-fog/10 focus-within:bg-fog/10">
              <button type="button" aria-current={active ? 'true' : undefined} onClick={() => choose(d)} className="flex min-w-0 flex-1 items-center gap-3 px-3 py-2.5 text-left outline-none">
                <Icon className={`size-5 shrink-0 ${active ? 'text-lilac' : 'text-haze'}`} aria-hidden />
                <span className="min-w-0 flex-1">
                  <span className={`block truncate text-sm font-semibold ${active ? 'text-lilac' : ''}`}>{d.name}</span>
                  {self && <span className="block text-xs text-haze">Este dispositivo</span>}
                </span>
                {active && <Volume2 className="size-4 shrink-0 text-lilac" aria-hidden />}
              </button>
              {self && (
                <button type="button" onClick={() => setEditing(true)} className="mr-2 shrink-0 rounded-full px-2 py-1 text-xs font-semibold text-haze underline-offset-4 hover:text-fog hover:underline">
                  Cambiar nombre
                </button>
              )}
            </li>
          );
        })}
      </ul>
      {devices.length <= 1 && <p className="px-3 pt-1 pb-2.5 text-xs text-haze">Abre OmniPlayer con tu cuenta en otro dispositivo para verlo aquí.</p>}
    </div>,
    host,
  );
}

function RenameForm({ initial, onDone }: { initial: string; onDone: () => void }) {
  const rename = useDevices((s) => s.rename);
  const [value, setValue] = useState(initial);
  const [error, setError] = useState('');
  const inputId = useId();
  const submit = (e: FormEvent) => {
    e.preventDefault();
    if (rename(value)) onDone();
    else setError('Escribe un nombre de 1 a 60 caracteres.');
  };
  return (
    <form onSubmit={submit} className="flex flex-col gap-2 px-3 py-2.5">
      <label htmlFor={inputId} className="text-xs font-medium text-haze">
        Nombre del dispositivo
      </label>
      <input
        id={inputId}
        value={value}
        onChange={(e) => {
          setValue(e.target.value);
          setError('');
        }}
        maxLength={60}
        autoFocus
        onFocus={(e) => e.target.select()}
        className={`${inputClass} px-3 py-2 text-sm`}
      />
      <ErrorText>{error}</ErrorText>
      <div className="flex justify-end gap-2">
        <button type="button" onClick={onDone} className="rounded-full px-3 py-1.5 text-sm font-semibold text-haze hover:text-fog">
          Cancelar
        </button>
        <button type="submit" className="bg-brand rounded-full px-4 py-1.5 text-sm font-semibold text-white shadow-lg shadow-violet/25 transition hover:scale-[1.02] active:scale-[0.98]">
          Guardar
        </button>
      </div>
    </form>
  );
}
