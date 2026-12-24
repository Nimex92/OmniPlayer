/** Elegir, entre los resultados de YouTube, el vídeo que es de verdad la canción pedida (no un directo ni un karaoke). */

export interface Candidate {
  id: string;
  title: string;
  channel: string;
  durationSec: number | null;
}

export interface Wanted {
  title: string;
  artist: string;
  durationSec: number;
}

/** Margen de duración respecto a la de Deezer. */
export const MAX_DIFF_SEC = 7;

/** Palabras que convierten una canción en otra cosa: si están en el vídeo y no en lo pedido (o al revés), resta. */
const QUALIFIERS = ['live', 'directo', 'en vivo', 'cover', 'karaoke', 'remix', 'sped up', 'slowed', 'nightcore', 'instrumental', '8d', 'reverb', 'acoustic', 'acustico'];

const norm = (s: string) =>
  s
    .normalize('NFD')
    .replace(/\p{M}/gu, '')
    .toLowerCase()
    .replace(/[^\p{L}\p{N}]+/gu, ' ')
    .trim();
const has = (text: string, word: string) => ` ${text} `.includes(` ${word} `);
/** El título sin lo que va entre paréntesis o corchetes: «Numb (Remastered)» → «numb». */
const mainTitle = (t: string) => norm(t.replace(/[([].*?[)\]]/g, ' ')) || norm(t);

function score(want: Wanted, c: Candidate): number {
  const title = norm(c.title);
  const channel = norm(c.channel);
  const wantTitle = norm(want.title);
  const artist = norm(want.artist);
  let s = 0;
  if (channel.endsWith(' topic')) s += 3;
  if (channel.replace(/ /g, '').includes(artist.replace(/ /g, '')) || channel.includes('vevo')) s += 2;
  if (title.includes('official audio')) s += 1;
  // Otro título es otra canción: ni el canal oficial lo compensa.
  s += title.includes(mainTitle(want.title)) ? 2 : -6;
  for (const q of QUALIFIERS) if (has(title, q) !== has(wantTitle, q)) s -= 5;
  return s;
}

/** El mejor candidato con duración a ±7 s y puntuación no negativa; a igualdad, la duración más parecida. Si no, falla. */
export function pickVideo(want: Wanted, candidates: Candidate[]): Candidate {
  const ranked = candidates
    .filter((c) => c.durationSec !== null && Math.abs(c.durationSec - want.durationSec) <= MAX_DIFF_SEC)
    .map((c) => ({ c, s: score(want, c), d: Math.abs(c.durationSec! - want.durationSec) }))
    .toSorted((a, b) => b.s - a.s || a.d - b.d);
  if (!ranked.length) throw new Error(`No he encontrado en YouTube «${want.title}» de ${want.artist} con una duración parecida.`);
  if (ranked[0]!.s < 0) throw new Error(`De «${want.title}» de ${want.artist} solo he encontrado en YouTube versiones (directos, karaokes, remixes…), no la original.`);
  return ranked[0]!.c;
}

/** El videoclip suele durar más que la canción (intro, final): de −5 s a +90 s. */
export const CLIP_MIN_DIFF = -5;
export const CLIP_MAX_DIFF = 90;
const CLIP_WORDS = ['official video', 'official music video', 'music video', 'videoclip', 'video oficial', 'videoclip oficial'];
const NOT_CLIP = ['visualizer', 'lyric', 'lyrics', 'letra', 'letras', 'audio', 'official audio'];

/**
 * Hasta tres candidatos a videoclip, del más probable al menos. Que sea de verdad la misma grabación lo decide luego
 * la comparación del sonido (sync.ts); aquí solo se descarta lo que claramente no es un clip.
 */
export function pickClips(want: Wanted, candidates: Candidate[]): Candidate[] {
  const wantTitle = norm(want.title);
  const artist = norm(want.artist).replace(/ /g, '');
  return candidates
    .filter((c) => c.durationSec !== null && c.durationSec - want.durationSec >= CLIP_MIN_DIFF && c.durationSec - want.durationSec <= CLIP_MAX_DIFF)
    .map((c) => {
      const title = norm(c.title);
      const channel = norm(c.channel);
      let s = title.includes(mainTitle(want.title)) ? 2 : -6;
      if (CLIP_WORDS.some((w) => title.includes(w))) s += 3;
      if (channel.replace(/ /g, '').includes(artist) || channel.includes('vevo')) s += 2;
      if (NOT_CLIP.some((w) => has(title, w))) s -= 4;
      // Un directo o una versión es otra grabación: ni «official video» ni el canal lo compensan.
      for (const q of QUALIFIERS) if (has(title, q) !== has(wantTitle, q)) s -= 10;
      return { c, s, d: Math.abs(c.durationSec! - want.durationSec) };
    })
    .filter((x) => x.s > 0)
    .toSorted((a, b) => b.s - a.s || a.d - b.d)
    .slice(0, 3)
    .map((x) => x.c);
}
