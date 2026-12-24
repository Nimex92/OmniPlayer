import { describe, expect, it } from 'vitest';
import { profileLine } from '../../src/ui/format.ts';

describe('línea del perfil', () => {
  it('con escuchas del mes (tuyo)', () => {
    expect(profileLine(1, 1)).toBe('1 lista pública · 1 escucha este mes');
    expect(profileLine(2, 0)).toBe('2 listas públicas · 0 escuchas este mes');
  });
  it('sin escuchas (el de otra persona)', () => {
    expect(profileLine(0)).toBe('0 listas públicas');
  });
});
