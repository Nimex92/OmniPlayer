/** Para comparar nombres sin tildes ni mayúsculas: «Álvaro» → «alvaro». */
export const fold = (text: string): string => text.normalize('NFD').replace(/\p{Mn}/gu, '').toLowerCase();
