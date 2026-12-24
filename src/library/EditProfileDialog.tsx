import { useId, useRef, useState, type FormEvent } from 'react';
import type { MyProfile } from '../api/types.ts';
import { Modal } from '../ui/Dialog.tsx';
import { Avatar } from '../ui/Avatar.tsx';
import { btnMd, ErrorText, inputClass, PrimaryButton, secondaryButton } from '../ui/Field.tsx';
import { useProfileActions } from './profile.ts';

const ACCEPT = 'image/jpeg,image/png,image/webp,image/gif';

/** Editar perfil: el nombre (se guarda con «Guardar») y la foto (se sube al elegirla). */
export function EditProfileDialog({ profile, onClose }: { profile: MyProfile; onClose: () => void }) {
  const actions = useProfileActions();
  const [name, setName] = useState(profile.name);
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);
  const nameId = useId();
  const file = useRef<HTMLInputElement>(null);

  const run = async (job: () => Promise<void>, done = false) => {
    setBusy(true);
    setError('');
    try {
      await job();
      if (done) onClose();
      else setBusy(false);
    } catch (e) {
      setError((e as Error).message);
      setBusy(false);
    }
  };
  const submit = (e: FormEvent) => {
    e.preventDefault();
    return run(() => actions.rename(name.trim()), true);
  };

  return (
    <Modal onClose={onClose}>
      {(titleId) => (
        <form onSubmit={submit} className="flex flex-col gap-4">
          <h2 id={titleId} className="text-xl font-bold">
            Editar perfil
          </h2>
          <div className="flex items-center gap-4">
            <Avatar person={profile} className="size-20 text-3xl" />
            <div className="flex flex-wrap gap-2">
              <button type="button" disabled={busy} onClick={() => file.current?.click()} className={`${secondaryButton} px-4 py-1.5 text-sm`}>
                {profile.avatarVersion === null ? 'Subir foto' : 'Cambiar foto'}
              </button>
              {profile.avatarVersion !== null && (
                <button type="button" disabled={busy} onClick={() => run(actions.removeAvatar)} className="rounded-full px-1 text-sm font-semibold text-haze underline-offset-4 hover:text-fog hover:underline disabled:opacity-50">
                  Quitar foto
                </button>
              )}
            </div>
            <input
              ref={file}
              type="file"
              accept={ACCEPT}
              hidden
              onChange={(e) => {
                const f = e.target.files?.[0];
                e.target.value = '';
                if (f) void run(() => actions.uploadAvatar(f));
              }}
            />
          </div>
          <div className="flex flex-col gap-1.5">
            <label htmlFor={nameId} className="text-sm font-medium text-haze">
              Nombre
            </label>
            <input id={nameId} value={name} onChange={(e) => setName(e.target.value)} required maxLength={80} className={inputClass} />
          </div>
          <ErrorText>{error}</ErrorText>
          <div className="flex justify-end gap-2">
            <button type="button" onClick={onClose} className={`${secondaryButton} ${btnMd}`}>
              Cancelar
            </button>
            <PrimaryButton type="submit" disabled={busy || !name.trim()}>
              Guardar
            </PrimaryButton>
          </div>
        </form>
      )}
    </Modal>
  );
}
