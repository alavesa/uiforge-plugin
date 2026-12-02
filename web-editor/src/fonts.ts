// Advance widths of the vanilla ascii font, identical to core's VanillaFontMetrics (visible columns + 1).
const WIDTHS = new Array<number>(128).fill(6);
for (const c of "!,.:;i|'") WIDTHS[c.charCodeAt(0)] = 2;
WIDTHS["l".charCodeAt(0)] = 3;
WIDTHS["`".charCodeAt(0)] = 3;
for (const c of ' It[]"*') WIDTHS[c.charCodeAt(0)] = 4;
for (const c of "fk<>(){}") WIDTHS[c.charCodeAt(0)] = 5;
WIDTHS["@".charCodeAt(0)] = 7;
WIDTHS["~".charCodeAt(0)] = 7;
WIDTHS[0] = 0;

export const LINE_HEIGHT = 9;
export const GLYPH_HEIGHT = 8;

export function charWidth(codePoint: number, bold: boolean): number {
  const w = codePoint < 128 ? (WIDTHS[codePoint] ?? 6) : 6;
  return w === 0 ? 0 : w + (bold ? 1 : 0);
}

export function textWidth(text: string, bold: boolean): number {
  let total = 0;
  for (const ch of text) total += charWidth(ch.codePointAt(0) ?? 0, bold);
  return total;
}

/** Advance of one character in a positioned-text font of the given height (core TextFontVariant.advance). */
export function scaledAdvance(codePoint: number, height: number, bold: boolean): number {
  const base = charWidth(codePoint, false);
  if (base === 0) return 0;
  return Math.floor(0.5 + ((base - 1) * height) / GLYPH_HEIGHT) + 1 + (bold ? 1 : 0);
}
