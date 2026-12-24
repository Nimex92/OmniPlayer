import { avatarUrl } from '../api/client.ts';
import type { Person } from '../api/types.ts';

/** Foto de perfil redonda; sin foto, la inicial del nombre sobre el degradado violeta. Pon el tamaño en `className`. */
export function Avatar({ person, className = 'size-10' }: { person: Person; className?: string }) {
  if (person.avatarVersion !== null) {
    return <img src={avatarUrl(person.id, person.avatarVersion)} alt="" className={`shrink-0 rounded-full bg-plum-3 object-cover ${className}`} />;
  }
  return (
    <span aria-hidden className={`bg-brand grid shrink-0 place-items-center rounded-full font-display font-bold text-white uppercase ${className}`}>
      {person.name.slice(0, 1)}
    </span>
  );
}
