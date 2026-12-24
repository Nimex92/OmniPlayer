import { useState } from 'react';
import { avatarUrl } from '../api/client.ts';
import type { Person } from '../api/types.ts';

/** Foto de perfil redonda; sin foto (o si no carga), la inicial del nombre sobre el degradado violeta. Pon el tamaño en `className`. */
export function Avatar({ person, className = 'size-10' }: { person: Person; className?: string }) {
  const [failed, setFailed] = useState<string | null>(null);
  const src = person.avatarVersion !== null ? avatarUrl(person.id, person.avatarVersion) : null;
  if (src !== null && failed !== src) {
    return <img src={src} alt="" onError={() => setFailed(src)} className={`shrink-0 rounded-full bg-plum-3 object-cover ${className}`} />;
  }
  return (
    <span aria-hidden className={`bg-brand grid shrink-0 place-items-center rounded-full font-display font-bold text-white uppercase ${className}`}>
      {person.name.slice(0, 1)}
    </span>
  );
}
