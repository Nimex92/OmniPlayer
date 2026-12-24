import { create } from 'zustand';

/** Qué enseña el buscador: todo, solo tu biblioteca o solo canciones de fuera. Se recuerda en este dispositivo. */
export type SearchScope = 'all' | 'library' | 'outside';
const KEY = 'omniplayer:buscar-en';
const read = (): SearchScope => {
  const v = typeof localStorage === 'undefined' ? null : localStorage.getItem(KEY);
  return v === 'library' || v === 'outside' ? v : 'all';
};
export const useSearchScope = create<{ scope: SearchScope; set: (s: SearchScope) => void }>((set) => ({
  scope: read(),
  set: (scope) => {
    localStorage.setItem(KEY, scope);
    set({ scope });
  },
}));
