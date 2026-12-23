/** Las tres ondas del logo; laten mientras suena la música (y se quedan quietas con «reducir movimiento»). */
export function Waves({ playing }: { playing: boolean }) {
  return (
    <svg viewBox="0 0 40 80" className={`waves h-full ${playing ? 'is-playing' : ''}`} aria-hidden>
      <defs>
        <linearGradient id="waves-g" x1="0" y1="0" x2="0" y2="1">
          <stop offset="0" stopColor="#a78bfa" />
          <stop offset="1" stopColor="#d946ef" />
        </linearGradient>
      </defs>
      <g fill="none" stroke="url(#waves-g)" strokeLinecap="round" strokeWidth="3">
        <path d="M36 6 A34 34 0 0 0 36 74" />
        <path d="M36 18 A22 22 0 0 0 36 62" />
        <path d="M36 30 A10 10 0 0 0 36 50" />
      </g>
    </svg>
  );
}
