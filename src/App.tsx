import { useEffect } from 'react';
import { Navigate, Route, Routes, useLocation, useNavigate } from 'react-router-dom';
import { useQueryClient } from '@tanstack/react-query';
import { UNAUTHORIZED_EVENT } from './api/client.ts';
import { ME_KEY, useSession } from './auth/useSession.ts';
import { LoginPage } from './auth/LoginPage.tsx';
import { InvitePage } from './auth/InvitePage.tsx';
import { Layout } from './ui/Layout.tsx';
import { AlbumsPage } from './library/AlbumsPage.tsx';
import { ArtistsPage } from './library/ArtistsPage.tsx';
import { ArtistPage } from './library/ArtistPage.tsx';
import { AlbumPage } from './library/AlbumPage.tsx';
import { SearchPage } from './library/SearchPage.tsx';
import { HomePage } from './library/HomePage.tsx';
import { LikedPage } from './library/LikedPage.tsx';
import { PlaylistPage } from './library/PlaylistPage.tsx';
import { MixPage } from './library/MixPage.tsx';
import { TopPage } from './library/TopPage.tsx';
import { DiscoverArtistPage } from './library/DiscoverArtistPage.tsx';
import { MyProfilePage, UserProfilePage } from './library/ProfilePage.tsx';
import { LibraryPage as MyLibraryPage } from './library/LibraryList.tsx';
import { AdminLayout } from './admin/AdminLayout.tsx';
import { UsersPage } from './admin/UsersPage.tsx';
import { LibraryPage } from './admin/LibraryPage.tsx';
import { UploadPage } from './admin/UploadPage.tsx';
import { DownloadsPage } from './admin/DownloadsPage.tsx';

/** Si la API responde 401 (sesión caducada o cuenta desactivada), a «Entrar» sin tocar la cola del reproductor. */
function useUnauthorizedRedirect() {
  const navigate = useNavigate();
  const location = useLocation();
  const qc = useQueryClient();
  useEffect(() => {
    const onUnauthorized = () => {
      qc.setQueryData(ME_KEY, null);
      if (location.pathname === '/entrar' || location.pathname.startsWith('/invitacion/')) return;
      navigate(`/entrar?volver=${encodeURIComponent(location.pathname + location.search)}`, { replace: true });
    };
    window.addEventListener(UNAUTHORIZED_EVENT, onUnauthorized);
    return () => window.removeEventListener(UNAUTHORIZED_EVENT, onUnauthorized);
  }, [navigate, location, qc]);
}

function RequireUser({ children }: { children: React.ReactNode }) {
  const { user, loading } = useSession();
  const location = useLocation();
  if (loading) return null;
  if (!user) return <Navigate to={`/entrar?volver=${encodeURIComponent(location.pathname + location.search)}`} replace />;
  return children;
}

export function App() {
  useUnauthorizedRedirect();
  return (
    <Routes>
      <Route path="/entrar" element={<LoginPage />} />
      <Route path="/invitacion/:token" element={<InvitePage />} />
      <Route
        element={
          <RequireUser>
            <Layout />
          </RequireUser>
        }
      >
        <Route index element={<HomePage />} />
        <Route path="albumes" element={<AlbumsPage />} />
        <Route path="biblioteca" element={<MyLibraryPage />} />
        <Route path="me-gusta" element={<LikedPage />} />
        <Route path="listas/:id" element={<PlaylistPage />} />
        <Route path="mix" element={<MixPage />} />
        <Route path="mas-escuchado" element={<TopPage />} />
        <Route path="descubre/:id" element={<DiscoverArtistPage />} />
        <Route path="artistas" element={<ArtistsPage />} />
        <Route path="artistas/:id" element={<ArtistPage />} />
        <Route path="albumes/:id" element={<AlbumPage />} />
        <Route path="perfil" element={<MyProfilePage />} />
        <Route path="perfil/:id" element={<UserProfilePage />} />
        <Route path="buscar" element={<SearchPage />} />
        <Route path="admin" element={<AdminLayout />}>
          <Route index element={<Navigate to="usuarios" replace />} />
          <Route path="usuarios" element={<UsersPage />} />
          <Route path="biblioteca" element={<LibraryPage />} />
          <Route path="subir" element={<UploadPage />} />
          <Route path="descargas" element={<DownloadsPage />} />
        </Route>
      </Route>
      <Route path="*" element={<Navigate to="/" replace />} />
    </Routes>
  );
}
