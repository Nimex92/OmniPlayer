import { useState, type FormEvent } from 'react';
import { useNavigate, useParams } from 'react-router-dom';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { api, ApiError } from '../api/client.ts';
import type { User } from '../api/types.ts';
import { BrandHeader } from '../ui/Brand.tsx';
import { ErrorText, Field, PrimaryButton } from '../ui/Field.tsx';
import { ME_KEY } from './useSession.ts';

export function InvitePage() {
  const { token = '' } = useParams();
  const navigate = useNavigate();
  const qc = useQueryClient();
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);
  const invite = useQuery({
    queryKey: ['invite', token],
    queryFn: () => api<{ email: string; role: string }>(`/auth/invite/${encodeURIComponent(token)}`),
    retry: false,
  });

  const submit = async (e: FormEvent<HTMLFormElement>) => {
    e.preventDefault();
    const form = new FormData(e.currentTarget);
    if (form.get('password') !== form.get('repeat')) return setError('Las dos contraseñas no coinciden.');
    setBusy(true);
    setError('');
    try {
      const { user } = await api<{ user: User }>(`/auth/invite/${encodeURIComponent(token)}`, {
        method: 'POST',
        json: { name: form.get('name'), password: form.get('password') },
      });
      qc.setQueryData(ME_KEY, user);
      navigate('/', { replace: true });
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'No se ha podido crear la cuenta.');
      setBusy(false);
    }
  };

  return (
    <main className="mx-auto flex min-h-dvh max-w-sm flex-col justify-center px-6 py-12">
      <BrandHeader subtitle="Crea tu cuenta para escuchar la música de casa." />
      {invite.isPending && <p className="text-center text-haze">Comprobando la invitación…</p>}
      {invite.isError && <ErrorText>{invite.error.message} Pide un enlace nuevo a quien administra el servidor.</ErrorText>}
      {invite.data && (
        <form onSubmit={submit} className="flex flex-col gap-4">
          <p className="text-center text-sm text-haze">
            Invitación para <strong className="text-fog">{invite.data.email}</strong>
          </p>
          <Field label="Tu nombre" name="name" autoComplete="name" required maxLength={80} />
          <Field label="Contraseña" name="password" type="password" autoComplete="new-password" required minLength={8} />
          <Field label="Repite la contraseña" name="repeat" type="password" autoComplete="new-password" required minLength={8} />
          <ErrorText>{error}</ErrorText>
          <PrimaryButton type="submit" disabled={busy}>
            Crear cuenta
          </PrimaryButton>
        </form>
      )}
    </main>
  );
}
