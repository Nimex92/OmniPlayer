import { useParams } from 'react-router-dom';
import { useStopPreviewOnLeave } from '../player/preview.ts';
import { useSession } from '../auth/useSession.ts';
import { Loading, Problem } from '../ui/States.tsx';
import { Wash } from './Hero.tsx';
import { ExternalTrackList } from './ExternalTracks.tsx';
import { externalPicture, useExternalArtist } from './recs.ts';

const COLOR = 'hsl(250 40% 32%)';
const fans = new Intl.NumberFormat('es-ES');

/** Artista que no está en tu biblioteca: sus canciones más conocidas. El ▶ la descarga (admin) o pone el fragmento. */
export function DiscoverArtistPage() {
  const id = Number(useParams().id);
  const q = useExternalArtist(id);
  const admin = useSession().user?.role === 'admin';
  useStopPreviewOnLeave();
  if (q.isPending) return <Loading />;
  if (q.isError) return <Problem error={q.error} />;
  const { artist, tracks } = q.data;
  return (
    <article>
      <Wash color={COLOR}>
        <header className="flex flex-col items-center gap-5 pb-2 md:flex-row md:items-end md:gap-6">
          <img src={externalPicture(artist.deezerId)} alt="" className="size-48 rounded-full bg-plum-2 object-cover shadow-[0_8px_40px_rgb(0_0_0/0.55)] lg:size-56" />
          <div className="min-w-0 pb-1 text-center md:text-left">
            <p className="text-sm font-semibold text-fog/80">No está en tu biblioteca</p>
            <h1 className="font-display text-[clamp(2rem,5.5vw,5rem)] leading-[1.02] font-extrabold tracking-tight [overflow-wrap:anywhere]">{artist.name}</h1>
            <p className="mt-3 text-sm text-fog/80">{fans.format(artist.fans)} fans en Deezer</p>
          </div>
        </header>
      </Wash>
      <p className="mb-4 max-w-2xl text-sm text-haze">
        {admin ? 'Dale al play y la canción se descarga a tu biblioteca y empieza a sonar.' : 'Escucha 30 segundos de cada canción.'}
      </p>
      {tracks.length ? <ExternalTrackList label={`Canciones de ${artist.name}`} tracks={tracks} /> : <p className="text-haze">Deezer no tiene canciones de este artista.</p>}
      <p className="mt-8 text-xs text-haze/70">Datos y fragmentos de Deezer.</p>
    </article>
  );
}
