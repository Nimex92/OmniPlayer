import { useEffect, useRef } from 'react';
import { useSearchParams } from 'react-router-dom';
import { Chip } from '../ui/Field.tsx';
import { useAlbums } from './queries.ts';
import { AlbumGrid } from './AlbumGrid.tsx';
import { Loading, Problem } from '../ui/States.tsx';

export function AlbumsPage() {
  const [params, setParams] = useSearchParams();
  const recent = params.get('orden') === 'recientes';
  const q = useAlbums(recent ? 'recent' : 'title');
  const sentinel = useRef<HTMLDivElement>(null);
  const { hasNextPage, isFetchingNextPage, fetchNextPage } = q;

  useEffect(() => {
    const el = sentinel.current;
    if (!el) return;
    const io = new IntersectionObserver((entries) => {
      if (entries[0]?.isIntersecting && hasNextPage && !isFetchingNextPage) void fetchNextPage();
    }, { root: el.closest('[data-scroll]'), rootMargin: '600px' });
    io.observe(el);
    return () => io.disconnect();
  }, [hasNextPage, isFetchingNextPage, fetchNextPage]);

  const albums = q.data?.pages.flatMap((p) => p.items) ?? [];
  const total = q.data?.pages[0]?.total;
  return (
    <section>
      <div className="mt-2 mb-4 flex items-baseline justify-between gap-4 md:mt-6">
        <h1 className="text-3xl font-bold md:text-4xl">Álbumes</h1>
        {total != null && <span className="text-sm text-haze">{total} en la biblioteca</span>}
      </div>
      <div className="mb-6 flex gap-2">
        <Chip pressed={!recent} onClick={() => setParams({}, { replace: true })}>
          A–Z
        </Chip>
        <Chip pressed={recent} onClick={() => setParams({ orden: 'recientes' }, { replace: true })}>
          Añadidos hace poco
        </Chip>
      </div>
      {q.isPending && <Loading />}
      {q.isError && <Problem error={q.error} />}
      {q.data && total === 0 && <p className="text-haze">Todavía no hay música. Cuando el servidor termine de leer la biblioteca aparecerá aquí.</p>}
      <AlbumGrid albums={albums} />
      <div ref={sentinel} />
      {isFetchingNextPage && <Loading />}
    </section>
  );
}
