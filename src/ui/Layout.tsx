import { NavLink, Outlet, useLocation } from 'react-router-dom';
import { useEffect, useRef } from 'react';
import { Disc3, LogOut, Mic2, Search, Settings2 } from 'lucide-react';
import { useSession } from '../auth/useSession.ts';
import { Logo } from './Brand.tsx';
import { PlayerDock } from '../player/PlayerDock.tsx';

const NAV = [
  { to: '/', label: 'Álbumes', icon: Disc3, end: true },
  { to: '/artistas', label: 'Artistas', icon: Mic2, end: false },
  { to: '/buscar', label: 'Buscar', icon: Search, end: false },
];

/**
 * Escritorio: barra lateral y contenido en dos paneles sobre el fondo, y el reproductor ocupando la franja de abajo.
 * Móvil: cabecera, contenido a pantalla completa, minirreproductor flotante y navegación abajo.
 */
export function Layout() {
  const { user, logout } = useSession();
  const items = user?.role === 'admin' ? [...NAV, { to: '/admin', label: 'Administración', icon: Settings2, end: false }] : NAV;
  const scroller = useRef<HTMLDivElement>(null);
  const { pathname } = useLocation();

  // Al cambiar de página, arriba del todo (el panel de escritorio tiene su propio scroll).
  useEffect(() => {
    scroller.current?.scrollTo({ top: 0 });
    window.scrollTo({ top: 0 });
  }, [pathname]);

  return (
    <div className="min-h-dvh md:grid md:h-dvh md:grid-cols-[16rem_minmax(0,1fr)] md:grid-rows-[minmax(0,1fr)_auto] md:gap-2 md:p-2 md:pb-0">
      {/* Escritorio: barra lateral */}
      <aside className="hidden flex-col gap-6 rounded-lg bg-plum px-3 py-5 md:flex">
        <div className="flex items-center gap-3 px-3">
          <Logo />
          <span className="font-display text-xl font-bold">OmniPlayer</span>
        </div>
        <nav aria-label="Secciones" className="flex flex-col gap-0.5">
          {items.map(({ to, label, icon: Icon, end }) => (
            <NavLink
              key={to}
              to={to}
              end={end}
              className={({ isActive }) =>
                `flex items-center gap-4 rounded-md px-3 py-2.5 font-semibold transition-colors ${isActive ? 'bg-plum-2 text-fog' : 'text-haze hover:text-fog'}`
              }
            >
              <Icon className="size-5" aria-hidden /> {label}
            </NavLink>
          ))}
        </nav>
        <div className="mt-auto flex items-center justify-between gap-2 px-3 text-sm text-haze">
          <span className="truncate">{user?.name}</span>
          <button type="button" onClick={logout} aria-label="Cerrar sesión" className="rounded-md p-2 hover:bg-plum-2 hover:text-fog">
            <LogOut className="size-5" aria-hidden />
          </button>
        </div>
      </aside>

      <div ref={scroller} data-scroll className="relative min-w-0 md:overflow-y-auto md:rounded-lg md:bg-plum">
        {/* Móvil: cabecera */}
        <header className="flex items-center justify-between px-5 pt-[max(1rem,env(safe-area-inset-top))] md:hidden">
          <div className="flex items-center gap-2">
            <Logo className="size-8" />
            <span className="font-display text-lg font-bold">OmniPlayer</span>
          </div>
          <button type="button" onClick={logout} aria-label="Cerrar sesión" className="rounded-lg p-2 text-haze">
            <LogOut className="size-5" aria-hidden />
          </button>
        </header>
        <main className="px-5 pt-6 pb-44 md:px-6 md:pb-10">
          <Outlet />
        </main>
      </div>

      <PlayerDock />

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
            {label === 'Administración' ? 'Admin' : label}
          </NavLink>
        ))}
      </nav>
    </div>
  );
}
