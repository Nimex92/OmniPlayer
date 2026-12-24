import { Link, NavLink, Outlet, useLocation } from 'react-router-dom';
import { useEffect, useRef } from 'react';
import { House, Library, Search, Settings2 } from 'lucide-react';
import { useSession } from '../auth/useSession.ts';
import { Avatar } from './Avatar.tsx';
import { Logo } from './Brand.tsx';
import { TopBar } from './TopBar.tsx';
import { PlayerDock } from '../player/PlayerDock.tsx';
import { DownloadNotice } from '../library/DownloadNotice.tsx';
import { CreatePlaylistButton, LibraryList } from '../library/LibraryList.tsx';
import { Toaster } from './Toast.tsx';
import { useResume } from '../player/resume.ts';
import { useDeviceLink } from '../player/devices.ts';

const MOBILE_NAV = [
  { to: '/', label: 'Inicio', icon: House, end: true },
  { to: '/buscar', label: 'Buscar', icon: Search, end: false },
  { to: '/biblioteca', label: 'Tu biblioteca', icon: Library, end: false },
];

/**
 * Escritorio: barra superior con el buscador, «Tu biblioteca» a la izquierda, el contenido en su panel
 * y el reproductor en la franja de abajo.
 * Móvil: cabecera, contenido a pantalla completa, minirreproductor flotante y navegación abajo.
 */
export function Layout() {
  const { user } = useSession();
  const items = user?.role === 'admin' ? [...MOBILE_NAV, { to: '/admin', label: 'Admin', icon: Settings2, end: false }] : MOBILE_NAV;
  const scroller = useRef<HTMLDivElement>(null);
  const { pathname } = useLocation();
  useResume();
  useDeviceLink();

  // Al cambiar de página, arriba del todo (el panel de escritorio tiene su propio scroll).
  useEffect(() => {
    scroller.current?.scrollTo({ top: 0 });
    window.scrollTo({ top: 0 });
  }, [pathname]);

  return (
    <div className="min-h-dvh md:grid md:h-dvh md:grid-cols-[18rem_minmax(0,1fr)] md:grid-rows-[auto_minmax(0,1fr)_auto] md:gap-x-2 md:px-2">
      <TopBar />

      {/* Escritorio: «Tu biblioteca» */}
      <aside aria-label="Tu biblioteca" className="hidden min-h-0 flex-col rounded-lg bg-plum pt-4 md:flex">
        <div className="mb-3 flex items-center justify-between gap-2 px-4">
          <h2 className="flex items-center gap-3 font-bold">
            <Library className="size-6 text-haze" aria-hidden /> Tu biblioteca
          </h2>
          <CreatePlaylistButton />
        </div>
        <LibraryList compact />
      </aside>

      <div ref={scroller} data-scroll className="relative min-w-0 md:overflow-y-auto md:rounded-lg md:bg-plum">
        {/* Móvil: cabecera */}
        <header className="flex items-center justify-between px-5 pt-[max(1rem,env(safe-area-inset-top))] md:hidden">
          <div className="flex items-center gap-2">
            <Logo className="size-8" />
            <span className="font-display text-lg font-bold">OmniPlayer</span>
          </div>
          {user && (
            <Link to="/perfil" aria-label="Tu perfil" title={user.name} className="rounded-full">
              <Avatar person={user} className="size-9 text-sm" />
            </Link>
          )}
        </header>
        <main className="px-5 pt-6 pb-44 md:px-6 md:pb-10">
          <Outlet />
        </main>
      </div>

      <PlayerDock />
      <DownloadNotice />
      <Toaster />

      {/* Móvil: navegación inferior, fundida con el fondo */}
      <nav
        aria-label="Secciones"
        className="fixed inset-x-0 bottom-0 z-20 flex bg-linear-to-t from-ink from-55% to-ink/0 pt-6 pb-[env(safe-area-inset-bottom)] md:hidden"
      >
        {items.map(({ to, label, icon: Icon, end }) => (
          <NavLink
            key={to}
            to={to}
            end={end}
            className={({ isActive }) => `flex flex-1 flex-col items-center gap-1 py-2 text-[11px] font-medium ${isActive ? 'text-fog' : 'text-haze'}`}
          >
            <Icon className="size-6" aria-hidden />
            {label}
          </NavLink>
        ))}
      </nav>
    </div>
  );
}
