import { useState } from 'react';
import { Chip } from '../ui/Field.tsx';
import { Loading, Problem } from '../ui/States.tsx';
import { ArtistCard, Shelf } from './Cards.tsx';
import { useTopArtists, useTopTracks, type TopRange } from './recs.ts';
import { TrackList } from './TrackList.tsx';

/** Lo más escuchado: tus artistas y canciones, del último mes o de siempre. */
export function TopPage() {
  const [range, setRange] = useState<TopRange>('30d');
  const tracks = useTopTracks(range);
  const artists = useTopArtists(range);
  const error = tracks.error ?? artists.error;
  return (
    <section>
      <h1 className="mt-2 mb-4 text-3xl font-bold md:mt-4 md:text-5xl md:font-extrabold md:tracking-tight">Lo más escuchado</h1>
      <div className="mb-6 flex gap-2">
        <Chip pressed={range === '30d'} onClick={() => setRange('30d')}>
          Últimos 30 días
        </Chip>
        <Chip pressed={range === 'all'} onClick={() => setRange('all')}>
          Siempre
        </Chip>
      </div>
      {error && <Problem error={error} />}
      {(tracks.isPending || artists.isPending) && <Loading />}
      {tracks.data && !tracks.data.length && (
        <p className="text-haze">{range === '30d' ? 'Este mes todavía no has escuchado nada entero.' : 'Todavía no has escuchado nada entero.'} Cuenta lo que escuchas al menos 30 segundos.</p>
      )}
      <Shelf title="Tus artistas más escuchados" label="Tus artistas más escuchados">
        {(artists.data ?? []).map((a) => (
          <ArtistCard key={a.id} artist={a} subtitle={a.plays === 1 ? '1 escucha' : `${a.plays} escuchas`} />
        ))}
      </Shelf>
      {tracks.data && tracks.data.length > 0 && (
        <>
          <h2 className="mb-2 text-2xl font-bold">Canciones</h2>
          <TrackList tracks={tracks.data} showAlbum source={{ label: 'la lista', name: 'Lo más escuchado', to: '/mas-escuchado' }} />
        </>
      )}
    </section>
  );
}
