import { NavLink, Outlet } from 'react-router-dom';
import { Disc3, LogOut, Mic2, Search, Settings2 } from 'lucide-react';
import { useSession } from '../auth/useSession.ts';
import { Logo } from './Brand.tsx';
import { PlayerDock } from '../player/PlayerDock.tsx';

const NAV = [
  { to: '/', label: 'Álbumes', icon: Disc3, end: true },
  { to: '/artistas', label: 'Artistas', icon: Mic2, end: false },
  { to: '/buscar', label: 'Buscar', icon: Search, end: false },
];

export function Layout() {
  const { user, logout } = useSession();
  const items = user?.role === 'admin' ? [...NAV, { to: '/admin', label: 'Administración', icon: Settings2, end: false }] : NAV;

  return (
    <div className="min-h-dvh md:grid md:grid-cols-[15rem_1fr]">
      {/* Escritorio: barra lateral */}
      <aside className="sticky top-0 hidden h-dvh flex-col gap-8 border-r border-line/60 px-5 py-6 md:flex">
        <div className="flex items-center gap-3">
          <Logo />
          <span className="font-display text-xl font-bold">OmniPlayer</span>
        </div>
        <nav aria-label="Secciones" className="flex flex-col gap-1">
          {items.map(({ to, label, icon: Icon, end }) => (
            <NavLink
              key={to}
              to={to}
              end={end}
              className={({ isActive }) =>
                `flex items-center gap-3 rounded-xl px-3 py-2.5 font-medium ${isActive ? 'bg-plum-2 text-fog' : 'text-haze hover:text-fog'}`
              }
            >
              <Icon className="size-5" aria-hidden /> {label}
            </NavLink>
          ))}
        </nav>
        <div className="mt-auto flex items-center justify-between gap-2 pb-24 text-sm text-haze">
          <span className="truncate">{user?.name}</span>
          <button type="button" onClick={logout} aria-label="Cerrar sesión" className="rounded-lg p-2 hover:text-fog">
            <LogOut className="size-5" aria-hidden />
          </button>
        </div>
      </aside>

      <div className="min-w-0">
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
        <main className="px-5 pt-6 pb-44 md:px-10 md:pt-10 md:pb-32">
          <Outlet />
        </main>
      </div>

      <PlayerDock />

      {/* Móvil: navegación inferior */}
      <nav
        aria-label="Secciones"
        className="fixed inset-x-0 bottom-0 z-20 flex border-t border-line/60 bg-ink/95 pb-[env(safe-area-inset-bottom)] backdrop-blur md:hidden"
      >
        {items.map(({ to, label, icon: Icon, end }) => (
          <NavLink
            key={to}
            to={to}
            end={end}
            className={({ isActive }) => `flex flex-1 flex-col items-center gap-1 py-2.5 text-[11px] font-medium ${isActive ? 'text-fog' : 'text-haze'}`}
          >
            <Icon className="size-5" aria-hidden />
            {label === 'Administración' ? 'Admin' : label}
          </NavLink>
        ))}
      </nav>
    </div>
  );
}
