import { Navigate, NavLink, Outlet } from 'react-router-dom';
import { useSession } from '../auth/useSession.ts';

const TABS = [
  { to: '/admin/usuarios', label: 'Usuarios' },
  { to: '/admin/biblioteca', label: 'Biblioteca' },
  { to: '/admin/subir', label: 'Subir música' },
  { to: '/admin/descargas', label: 'Descargas' },
];

export function AdminLayout() {
  const { user } = useSession();
  if (user?.role !== 'admin') return <Navigate to="/" replace />;
  return (
    <section>
      <h1 className="mt-2 mb-5 text-3xl font-bold md:mt-6 md:text-4xl">Administración</h1>
      <nav aria-label="Administración" className="mb-8 flex gap-2 overflow-x-auto">
        {TABS.map((t) => (
          <NavLink
            key={t.to}
            to={t.to}
            className={({ isActive }) => `shrink-0 rounded-full px-4 py-2 text-sm font-semibold ${isActive ? 'bg-fog text-ink' : 'bg-plum-2 text-haze hover:text-fog'}`}
          >
            {t.label}
          </NavLink>
        ))}
      </nav>
      <Outlet />
    </section>
  );
}
