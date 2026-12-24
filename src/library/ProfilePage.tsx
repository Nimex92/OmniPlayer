import { useState, type ReactNode } from 'react';
import { Navigate, useParams } from 'react-router-dom';
import type { Person, Playlist } from '../api/types.ts';
import { useSession } from '../auth/useSession.ts';
import { Avatar } from '../ui/Avatar.tsx';
import { btnMd, secondaryButton } from '../ui/Field.tsx';
import { plural, profileLine } from '../ui/format.ts';
import { Loading, Problem } from '../ui/States.tsx';
import { ArtistCard, PlaylistCard, Shelf } from './Cards.tsx';
import { EditProfileDialog } from './EditProfileDialog.tsx';
import { usePlaylists } from './mine.ts';
import { useMyProfile, useUserProfile } from './profile.ts';
import { useTopArtists, useTopTracks } from './recs.ts';
import { TrackList } from './TrackList.tsx';

function Head({ person, line, children }: { person: Person; line: string; children?: ReactNode }) {
  return (
    <header className="flex flex-col items-center gap-5 pt-2 md:flex-row md:items-end md:gap-6 md:pt-4">
      <Avatar person={person} className="size-40 text-7xl shadow-[0_8px_40px_rgb(0_0_0/0.55)] md:size-52" />
      <div className="min-w-0 text-center md:pb-1 md:text-left">
        <p className="text-sm font-bold">Perfil</p>
        <h1 className="line-clamp-2 font-display text-[clamp(2rem,6vw,5rem)] leading-[1.02] font-extrabold tracking-tight [overflow-wrap:anywhere]">{person.name}</h1>
        <p className="mt-3 text-sm text-fog/80">{line}</p>
        {children}
      </div>
    </header>
  );
}

/** Listas públicas de una persona. */
function PublicLists({ lists, own = false }: { lists: Playlist[]; own?: boolean }) {
  return (
    <section className="mt-8">
      <h2 className="mb-2 text-2xl font-bold">Listas públicas</h2>
      {!lists.length && <p className="text-haze">{own ? 'Aún no tienes listas públicas.' : 'Aún no tiene listas públicas.'}</p>}
      <ul aria-label="Listas públicas" className="grid grid-cols-[repeat(auto-fill,minmax(9rem,1fr))] gap-3">
        {lists.map((p) => (
          <li key={p.id}>
            <PlaylistCard playlist={p} />
          </li>
        ))}
      </ul>
    </section>
  );
}

const Private = () => <p className="mb-3 text-sm text-haze">Solo lo ves tú</p>;

/** Tu perfil: nombre y foto, lo más escuchado del mes (solo tuyo), tus listas públicas y la cuenta. */
export function MyProfilePage() {
  const { user, logout } = useSession();
  const q = useMyProfile();
  const artists = useTopArtists('30d');
  const tracks = useTopTracks('30d');
  const lists = usePlaylists();
  const [editing, setEditing] = useState(false);
  const p = q.data;
  const top = (tracks.data ?? []).slice(0, 10);
  const account = (
    <section className="mt-10">
      <h2 className="mb-2 text-2xl font-bold">Cuenta</h2>
      <dl className="mb-4 grid grid-cols-[auto_1fr] gap-x-6 gap-y-1 text-sm">
        <dt className="text-haze">Correo</dt>
        <dd>{user?.email}</dd>
        <dt className="text-haze">Servidor</dt>
        <dd>{window.location.host}</dd>
      </dl>
      <button type="button" onClick={logout} disabled={!user} className={`${secondaryButton} ${btnMd}`}>
        Cerrar sesión
      </button>
    </section>
  );
  // Aunque el perfil no cargue, la cuenta (y salir) sigue a mano: en el móvil no hay otro sitio.
  if (!p) {
    return (
      <article>
        {q.isError ? <Problem error={q.error} /> : <Loading />}
        {account}
      </article>
    );
  }
  return (
    <article>
      <Head person={p} line={profileLine(p.publicPlaylistCount, p.playsThisMonth)}>
        <button type="button" onClick={() => setEditing(true)} className={`${secondaryButton} ${btnMd} mt-4`}>
          Editar perfil
        </button>
      </Head>
      {artists.data && artists.data.length > 0 && (
        <div className="mt-8">
          <Shelf title="Tus artistas más escuchados este mes" label="Tus artistas más escuchados este mes">
            {artists.data.map((a) => (
              <ArtistCard key={a.id} artist={a} subtitle={plural(a.plays, 'escucha', 'escuchas')} />
            ))}
          </Shelf>
          <Private />
        </div>
      )}
      {top.length > 0 && (
        <section aria-label="Tus canciones más escuchadas este mes">
          <h2 className="mb-1 text-2xl font-bold">Tus canciones más escuchadas este mes</h2>
          <Private />
          <TrackList tracks={top} showAlbum source={{ label: 'la lista', name: 'Lo más escuchado', to: '/mas-escuchado' }} />
        </section>
      )}
      <PublicLists own lists={(lists.data ?? []).filter((l) => l.isPublic)} />
      {account}
      {editing && <EditProfileDialog profile={p} onClose={() => setEditing(false)} />}
    </article>
  );
}

/** El perfil de otra persona: solo su nombre, su foto y sus listas públicas. */
export function UserProfilePage() {
  const { id = '' } = useParams();
  const { user } = useSession();
  const q = useUserProfile(id);
  if (user?.id === id) return <Navigate to="/perfil" replace />;
  if (q.isPending) return <Loading />;
  if (q.isError) return <Problem error={q.error} />;
  const p = q.data;
  return (
    <article>
      <Head person={p} line={profileLine(p.publicPlaylistCount)} />
      <PublicLists lists={p.playlists} />
    </article>
  );
}
