import { useQuery, useQueryClient } from '@tanstack/react-query';
import { api } from '../api/client.ts';
import type { MyProfile, User, UserProfile } from '../api/types.ts';
import { ME_KEY } from '../auth/useSession.ts';

const MY_PROFILE = ['me', 'profile'] as const;
const MAX_AVATAR = 10 * 1024 * 1024;

export const useMyProfile = () => useQuery({ queryKey: MY_PROFILE, queryFn: async () => (await api<{ profile: MyProfile }>('/me/profile')).profile });

export const useUserProfile = (id: string) =>
  useQuery({ queryKey: ['users', id], queryFn: async () => (await api<{ profile: UserProfile }>(`/users/${id}`)).profile });

/** Cambiar el nombre o la foto: deja al día el perfil y la sesión (la barra) sin recargar nada más de «me». */
export function useProfileActions() {
  const qc = useQueryClient();
  const save = (profile: MyProfile) => {
    qc.setQueryData(MY_PROFILE, profile);
    qc.setQueryData<User | null>(ME_KEY, (u) => (u ? { ...u, name: profile.name, avatarVersion: profile.avatarVersion } : u));
  };
  const rename = async (name: string) => save((await api<{ profile: MyProfile }>('/me/profile', { method: 'PATCH', json: { name } })).profile);
  const uploadAvatar = async (file: File) => {
    if (!file.type) throw new Error('Usa una foto JPEG, PNG, WebP o GIF.');
    if (file.size > MAX_AVATAR) throw new Error('La foto no puede pasar de 10 MB.');
    save((await api<{ profile: MyProfile }>('/me/avatar', { method: 'PUT', body: file, headers: { 'content-type': file.type } })).profile);
  };
  const removeAvatar = async () => save((await api<{ profile: MyProfile }>('/me/avatar', { method: 'DELETE' })).profile);
  return { rename, uploadAvatar, removeAvatar };
}
