import { useQuery, useQueryClient } from '@tanstack/react-query';
import { api } from '../api/client.ts';
import type { User } from '../api/types.ts';

export const ME_KEY = ['me'] as const;

export function useSession() {
  const qc = useQueryClient();
  const me = useQuery({
    queryKey: ME_KEY,
    queryFn: async () => (await api<{ user: User }>('/auth/me')).user,
    retry: false,
    staleTime: 5 * 60_000,
  });
  const logout = async () => {
    await api('/auth/logout', { method: 'POST' }).catch(() => {});
    qc.setQueryData(ME_KEY, null);
    qc.removeQueries({ predicate: (q) => q.queryKey[0] !== 'me' });
  };
  return { user: me.data ?? null, loading: me.isPending, logout };
}
