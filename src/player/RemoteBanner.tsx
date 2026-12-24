import { Speaker } from 'lucide-react';
import { usePlayer } from './store.ts';

/** Franja violeta mientras la música suena en otro dispositivo (o en otra pestaña de este). */
export function RemoteBanner({ className = '' }: { className?: string }) {
  const remote = usePlayer((s) => s.remote);
  if (!remote) return null;
  return (
    <p role="status" className={`flex items-center gap-2 bg-violet px-4 py-1.5 text-sm font-semibold text-white ${className}`}>
      <Speaker className="size-4 shrink-0" aria-hidden />
      <span className="min-w-0 truncate">{remote.otherTab ? 'Suena en otra pestaña' : `Escuchando en ${remote.name}`}</span>
    </p>
  );
}
