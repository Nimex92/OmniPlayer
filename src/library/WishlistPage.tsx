import { useStopPreviewOnLeave } from '../player/preview.ts';
import { plural } from '../ui/format.ts';
import { Loading, Problem } from '../ui/States.tsx';
import { Wash } from './Hero.tsx';
import { WishlistList } from './ExternalTracks.tsx';
import { WishCover } from './PlaylistCover.tsx';
import { useWishlist } from './recs.ts';

const COLOR = 'hsl(220 50% 30%)';

/** Lista de deseos: canciones de fuera apuntadas con «La quiero». Más adelante OmniPlayer las buscará y descargará. */
export function WishlistPage() {
  const q = useWishlist();
  useStopPreviewOnLeave();
  return (
    <article>
      <Wash color={COLOR}>
        <header className="flex flex-col gap-5 pb-2 md:flex-row md:items-end md:gap-6">
          <WishCover className="mx-auto w-full max-w-64 rounded-md shadow-[0_8px_40px_rgb(0_0_0/0.55)] md:mx-0 md:size-48 lg:size-56" />
          <div className="min-w-0 pb-1">
            <h1 className="font-display text-[clamp(2rem,5.5vw,5rem)] leading-[1.02] font-extrabold tracking-tight">Lista de deseos</h1>
            <p className="mt-3 max-w-xl text-sm text-fog/80">
              {q.data && `${plural(q.data.length, 'canción', 'canciones')}. `}Lo que quieres tener. Cuando OmniPlayer pueda descargar música, buscará estas canciones y las bajará.
            </p>
          </div>
        </header>
      </Wash>
      {q.isPending && <Loading />}
      {q.isError && <Problem error={q.error} />}
      {q.data && !q.data.length && <p className="text-haze">Apunta aquí canciones con «La quiero» desde «Descubre fuera de tu biblioteca», en el inicio.</p>}
      {q.data && q.data.length > 0 && <WishlistList items={q.data} />}
    </article>
  );
}
