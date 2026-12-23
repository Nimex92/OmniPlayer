import { useState, type FormEvent } from 'react';
import { useNavigate, useSearchParams } from 'react-router-dom';
import { useQueryClient } from '@tanstack/react-query';
import { api, ApiError } from '../api/client.ts';
import type { User } from '../api/types.ts';
import { BrandHeader } from '../ui/Brand.tsx';
import { ErrorText, Field, PrimaryButton } from '../ui/Field.tsx';
import { ME_KEY } from './useSession.ts';

/** Ruta a la que volver tras entrar: solo rutas internas. */
export function safeReturn(v: string | null): string {
  return v && v.startsWith('/') && !v.startsWith('//') ? v : '/';
}

export function LoginPage() {
  const [params] = useSearchParams();
  const navigate = useNavigate();
  const qc = useQueryClient();
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);

  const submit = async (e: FormEvent<HTMLFormElement>) => {
    e.preventDefault();
    const form = new FormData(e.currentTarget);
    setBusy(true);
    setError('');
    try {
      const { user } = await api<{ user: User }>('/auth/login', { method: 'POST', json: { email: form.get('email'), password: form.get('password') } });
      qc.setQueryData(ME_KEY, user);
      navigate(safeReturn(params.get('volver')), { replace: true });
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'No se ha podido entrar.');
      setBusy(false);
    }
  };

  return (
    <main className="mx-auto flex min-h-dvh max-w-sm flex-col justify-center px-6 py-12">
      <BrandHeader subtitle="Tu música, en casa y fuera de ella." />
      <form onSubmit={submit} className="flex flex-col gap-4">
        <Field label="Correo" name="email" type="email" autoComplete="username" required />
        <Field label="Contraseña" name="password" type="password" autoComplete="current-password" required />
        <ErrorText>{error}</ErrorText>
        <PrimaryButton type="submit" disabled={busy}>
          Entrar
        </PrimaryButton>
      </form>
      <p className="mt-8 text-center text-sm text-haze">¿No tienes cuenta? Pide una invitación a quien administra el servidor.</p>
    </main>
  );
}
