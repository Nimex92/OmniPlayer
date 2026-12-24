import { describe, expect, it } from 'vitest';
import type { Track } from '../../src/api/types.ts';
import { mainArtists } from '../../src/library/PlaylistCover.tsx';

const t = (artist: string): Track => ({ id: artist, title: '', artist, album: '', albumId: '', artistId: '', trackNo: null, discNo: null, durationMs: null, codec: null, bitrate: null, hasCover: false, hasVideo: false, videoOffsetMs: null });

describe('artistas principales de una lista', () => {
  it('sin colaboraciones ni grafías repetidas, como mucho tres', () => {
    expect(mainArtists(['Piter-G', 'Piter G', 'David Guetta Feat. Estelle', 'david guetta', 'Sia ft. Kendrick', 'Kase.O', 'Otro'].map(t))).toBe('Piter-G, David Guetta, Sia');
    expect(mainArtists(['David Guetta (feat. Sia)', 'Eminem featuring Rihanna'].map(t))).toBe('David Guetta, Eminem');
  });
  it('no parte nombres de grupo con «&», «x» o comas', () => {
    expect(mainArtists(['Simon & Garfunkel', 'Earth, Wind & Fire', 'Ñandú', 'nandu'].map(t), 5)).toBe('Simon & Garfunkel, Earth, Wind & Fire, Ñandú');
  });
});
