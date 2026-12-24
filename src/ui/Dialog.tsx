import { useEffect, useId, useRef, useState, type FormEvent, type ReactNode } from 'react';
import { btnMd, ErrorText, inputClass, PrimaryButton, secondaryButton } from './Field.tsx';

/** Ventana modal pequeña (nombre de una lista, confirmar un borrado). Se cierra con Escape o «Cancelar». */
export function Modal({ onClose, children }: { onClose: () => void; children: (titleId: string) => ReactNode }) {
  const ref = useRef<HTMLDialogElement>(null);
  const titleId = useId();
  useEffect(() => {
    const d = ref.current;
    if (d && !d.open) d.showModal();
  }, []);
  return (
    <dialog
      ref={ref}
      aria-labelledby={titleId}
      onClose={onClose}
      onClick={(e) => e.target === ref.current && ref.current?.close()}
      className="m-auto w-[min(26rem,calc(100vw-2rem))] rounded-lg bg-plum-2 p-6 text-fog shadow-2xl shadow-black/60 backdrop:bg-black/60"
    >
      {children(titleId)}
    </dialog>
  );
}

export function PromptDialog({ title, label, initial = '', confirm, onSubmit, onClose, maxLength = 100, hint, extra }: { title: string; label: string; initial?: string; confirm: string; onSubmit: (value: string) => Promise<void>; onClose: () => void; maxLength?: number; hint?: ReactNode; extra?: { label: string; onClick: () => Promise<void> } }) {
  const [value, setValue] = useState(initial);
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);
  const inputId = useId();
  const submit = async (e: FormEvent) => {
    e.preventDefault();
    setBusy(true);
    try {
      await onSubmit(value.trim());
      onClose();
    } catch (err) {
      setError((err as Error).message);
      setBusy(false);
    }
  };
  return (
    <Modal onClose={onClose}>
      {(titleId) => (
        <form onSubmit={submit} className="flex flex-col gap-4">
          <h2 id={titleId} className="text-xl font-bold">
            {title}
          </h2>
          <div className="flex flex-col gap-1.5">
            <label htmlFor={inputId} className="text-sm font-medium text-haze">
              {label}
            </label>
            {hint && <p className="text-sm text-haze">{hint}</p>}
            <input
              id={inputId}
              value={value}
              onChange={(e) => {
                setValue(e.target.value);
                setError(''); // el aviso era del intento anterior
              }}
              required
              maxLength={maxLength} autoFocus onFocus={(e) => e.target.select()} className={inputClass} />
          </div>
          <ErrorText>{error}</ErrorText>
          <div className="flex flex-wrap items-center justify-end gap-2">
            {extra && (
              <button
                type="button"
                disabled={busy}
                onClick={async () => {
                  setBusy(true);
                  try {
                    await extra.onClick();
                    onClose();
                  } catch (err) {
                    setError((err as Error).message);
                    setBusy(false);
                  }
                }}
                className="mr-auto rounded-full px-1 text-sm font-semibold text-haze underline-offset-4 hover:text-fog hover:underline disabled:opacity-50"
              >
                {extra.label}
              </button>
            )}
            <button type="button" onClick={onClose} className={`${secondaryButton} ${btnMd}`}>
              Cancelar
            </button>
            <PrimaryButton type="submit" disabled={busy || !value.trim()}>
              {confirm}
            </PrimaryButton>
          </div>
        </form>
      )}
    </Modal>
  );
}

export function ConfirmDialog({ title, message, confirm, onConfirm, onClose }: { title: string; message: ReactNode; confirm: string; onConfirm: () => Promise<void>; onClose: () => void }) {
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  return (
    <Modal onClose={onClose}>
      {(titleId) => (
        <div className="flex flex-col gap-4">
          <h2 id={titleId} className="text-xl font-bold">
            {title}
          </h2>
          <p className="text-haze">{message}</p>
          <ErrorText>{error}</ErrorText>
          <div className="flex justify-end gap-2">
            <button type="button" onClick={onClose} className={`${secondaryButton} ${btnMd}`}>
              Cancelar
            </button>
            <PrimaryButton
              type="button"
              disabled={busy}
              onClick={async () => {
                setBusy(true);
                try {
                  await onConfirm();
                  onClose();
                } catch (err) {
                  setError((err as Error).message);
                  setBusy(false);
                }
              }}
            >
              {confirm}
            </PrimaryButton>
          </div>
        </div>
      )}
    </Modal>
  );
}
