import { useQuery } from '@tanstack/react-query';
import { api } from '../api/client.ts';
import type { Artist } from '../api/types.ts';

export function ArtistsPage() {
  useQuery({ queryKey: ['artists'], queryFn: () => api<{ items: Artist[] }>('/artists') });
  return <h1 className="text-3xl font-bold">Artistas</h1>;
}
