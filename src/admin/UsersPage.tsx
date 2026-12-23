import { useState, type FormEvent } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Copy } from 'lucide-react';
import { api, ApiError } from '../api/client.ts';
import type { User } from '../api/types.ts';
import { useSession } from '../auth/useSession.ts';
import { ErrorText, Field, PrimaryButton } from '../ui/Field.tsx';
import { Loading, Problem } from '../ui/States.tsx';

interface AdminUser extends User {
  disabled: boolean;
  createdAt: number;
  lastLoginAt: number | null;
}
interface Invite {
  id: string;
  email: string;
  role: 'admin' | 'user';
  expiresAt: number;
}

const date = (ms: number) => new Date(ms).toLocaleDateString('es-ES', { day: 'numeric', month: 'short', year: 'numeric' });
const roleName = (r: string) => (r === 'admin' ? 'Administrador' : 'Familia');

export function UsersPage() {
  const qc = useQueryClient();
  const { user: me } = useSession();
  const q = useQuery({ queryKey: ['admin', 'users'], queryFn: () => api<{ users: AdminUser[]; invites: Invite[] }>('/admin/users') });
  const [link, setLink] = useState('');
  const [error, setError] = useState('');
  const [copied, setCopied] = useState(false);
  const refresh = () => qc.invalidateQueries({ queryKey: ['admin', 'users'] });

  const invite = async (e: FormEvent<HTMLFormElement>) => {
    e.preventDefault();
    const form = new FormData(e.currentTarget);
    setError('');
    setCopied(false);
    try {
      const { url } = await api<{ url: string }>('/admin/invites', { method: 'POST', json: { email: form.get('email'), role: form.get('role') } });
      setLink(url);
      e.currentTarget?.reset();
      await refresh();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'No se ha podido crear la invitación.');
    }
  };

  const act = useMutation({
    mutationFn: ({ path, method, json }: { path: string; method: string; json?: unknown }) => api(path, { method, json }),
    onSuccess: refresh,
    onError: (err) => setError(err.message),
  });

  return (
    <div className="flex max-w-3xl flex-col gap-10">
      <div>
        <h2 className="mb-1 text-xl font-bold">Invitar</h2>
        <p className="mb-4 text-sm text-haze">Crea un enlace y envíaselo a esa persona. Caduca en 7 días.</p>
        <form onSubmit={invite} className="flex flex-col gap-4 sm:flex-row sm:items-end">
          <div className="flex-1">
            <Field label="Correo de la persona" name="email" type="email" required />
          </div>
          <div className="flex flex-col gap-1.5">
            <label htmlFor="invite-role" className="text-sm font-medium text-haze">
              Rol
            </label>
            <select id="invite-role" name="role" className="rounded-xl border border-line bg-plum-2 px-4 py-3">
              <option value="user">Familia</option>
              <option value="admin">Administrador</option>
            </select>
          </div>
          <PrimaryButton type="submit">Crear invitación</PrimaryButton>
        </form>
        <div className="mt-3">
          <ErrorText>{error}</ErrorText>
        </div>
        {link && (
          <div className="mt-4 flex gap-2">
            <input aria-label="Enlace de invitación" readOnly value={link} onFocus={(e) => e.target.select()} className="min-w-0 flex-1 rounded-xl border border-line bg-ink px-4 py-3 text-sm" />
            <button
              type="button"
              onClick={async () => {
                await navigator.clipboard?.writeText(link).catch(() => {});
                setCopied(true);
              }}
              className="flex items-center gap-2 rounded-xl border border-line px-4 font-semibold"
            >
              <Copy className="size-4" aria-hidden /> {copied ? 'Copiado' : 'Copiar enlace'}
            </button>
          </div>
        )}
      </div>

      {q.isPending && <Loading />}
      {q.isError && <Problem error={q.error} />}
      {q.data && q.data.invites.length > 0 && (
        <div>
          <h2 className="mb-3 text-xl font-bold">Invitaciones pendientes</h2>
          <ul aria-label="Invitaciones pendientes" className="flex flex-col gap-2">
            {q.data.invites.map((i) => (
              <li key={i.id} className="flex items-center justify-between gap-4 rounded-xl bg-plum-2 px-4 py-3">
                <span className="min-w-0">
                  <span className="block truncate font-medium">{i.email}</span>
                  <span className="block text-sm text-haze">
                    {roleName(i.role)}, caduca el {date(i.expiresAt)}
                  </span>
                </span>
                <button type="button" onClick={() => act.mutate({ path: `/admin/invites/${encodeURIComponent(i.id)}`, method: 'DELETE' })} className="text-sm font-semibold text-haze hover:text-fog">
                  Anular
                </button>
              </li>
            ))}
          </ul>
        </div>
      )}

      {q.data && (
        <div>
          <h2 className="mb-3 text-xl font-bold">Cuentas</h2>
          <ul aria-label="Cuentas" className="flex flex-col gap-2">
            {q.data.users.map((u) => (
              <li key={u.id} className={`flex flex-col gap-3 rounded-xl bg-plum-2 px-4 py-3 sm:flex-row sm:items-center ${u.disabled ? 'opacity-60' : ''}`}>
                <span className="min-w-0 flex-1">
                  <span className="block truncate font-medium">
                    {u.name} {u.id === me?.id && <span className="text-sm text-haze">(tú)</span>}
                  </span>
                  <span className="block truncate text-sm text-haze">
                    {u.email}. {roleName(u.role)}
                    {u.disabled ? ', desactivada' : ''}. {u.lastLoginAt ? `Entró por última vez el ${date(u.lastLoginAt)}.` : 'Aún no ha entrado.'}
                  </span>
                </span>
                <span className="flex gap-2 text-sm font-semibold">
                  <button type="button" className="rounded-lg border border-line px-3 py-1.5" onClick={() => act.mutate({ path: `/admin/users/${u.id}`, method: 'PATCH', json: { role: u.role === 'admin' ? 'user' : 'admin' } })}>
                    {u.role === 'admin' ? 'Quitar administrador' : 'Hacer administrador'}
                  </button>
                  <button type="button" className="rounded-lg border border-line px-3 py-1.5" onClick={() => act.mutate({ path: `/admin/users/${u.id}`, method: 'PATCH', json: { disabled: !u.disabled } })}>
                    {u.disabled ? 'Reactivar' : 'Desactivar'}
                  </button>
                  <button
                    type="button"
                    className="rounded-lg border border-orchid/50 px-3 py-1.5 text-pink-200"
                    onClick={() => {
                      if (confirm(`¿Borrar la cuenta de ${u.name}? No se puede deshacer; su historial de escuchas se conserva sin nombre.`)) {
                        act.mutate({ path: `/admin/users/${u.id}`, method: 'DELETE' });
                      }
                    }}
                  >
                    Borrar
                  </button>
                </span>
              </li>
            ))}
          </ul>
        </div>
      )}
    </div>
  );
}
