import { Link, NavLink } from 'react-router-dom';
import { House, LogOut, Settings2 } from 'lucide-react';
import { useSession } from '../auth/useSession.ts';
import { Avatar } from './Avatar.tsx';
import { Logo } from './Brand.tsx';
import { SearchBox } from './SearchBox.tsx';

/** Escritorio: logo, Inicio y el buscador en el centro; a la derecha, administración, la cuenta y salir. */
export function TopBar() {
  const { user, logout } = useSession();
  const round = 'grid size-12 shrink-0 place-items-center rounded-full bg-plum-2 text-haze transition hover:scale-105 hover:text-fog';
  return (
    <header className="col-span-2 hidden h-16 items-center gap-2 px-2 md:flex">
      <Link to="/" aria-label="OmniPlayer" className="grid size-12 shrink-0 place-items-center">
        <Logo className="size-8" />
      </Link>
      <div className="mx-auto flex w-full max-w-xl items-center gap-2">
        <NavLink to="/" end aria-label="Inicio" className={({ isActive }) => `${round} ${isActive ? 'text-fog' : ''}`}>
          <House className="size-6" aria-hidden />
        </NavLink>
        <SearchBox className="flex-1" focusOnSearch />
      </div>
      <div className="flex shrink-0 items-center gap-2">
        {user?.role === 'admin' && (
          <NavLink to="/admin" aria-label="Administración" title="Administración" className={({ isActive }) => `grid size-10 place-items-center rounded-full transition hover:text-fog ${isActive ? 'text-fog' : 'text-haze'}`}>
            <Settings2 className="size-5" aria-hidden />
          </NavLink>
        )}
        {user && (
          <Link to="/perfil" aria-label="Tu perfil" title={user.name} className="rounded-full border-4 border-plum-2 transition hover:scale-105">
            <Avatar person={user} className="size-10 text-sm" />
          </Link>
        )}
        <button type="button" onClick={logout} aria-label="Cerrar sesión" title="Cerrar sesión" className="grid size-10 place-items-center rounded-full text-haze transition hover:text-fog">
          <LogOut className="size-5" aria-hidden />
        </button>
      </div>
    </header>
  );
}
