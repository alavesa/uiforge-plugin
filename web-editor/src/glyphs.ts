// Port of core's glyph engine: space decomposition (quarter units), glyph keys, allocator, ascent math, advance.
import { scaledAdvance } from "./fonts";

export const QUARTERS = 4;
export const MAX_EXPONENT = 12;
export const ASCENT_BASE = 7;
export const CODEPOINT_FIRST = 0xe000;

export function decompose(quarters: number): number[] {
  if (quarters === 0) return [];
  const sign = quarters < 0 ? -1 : 1;
  const magnitude = Math.abs(quarters);
  const top = 1 << MAX_EXPONENT;
  const extra = Math.floor(magnitude / (top * 2)) * 2;
  const rest = magnitude - extra * top;
  const out: number[] = [];
  for (let i = 0; i < extra; i++) out.push(sign * top);
  for (let bit = MAX_EXPONENT; bit >= 0; bit--) if (rest & (1 << bit)) out.push(sign * (1 << bit));
  return out;
}

export function spaceKey(quarters: number): string {
  const whole = Math.trunc(quarters / QUARTERS);
  const frac = Math.abs(quarters % QUARTERS);
  const sign = quarters < 0 && whole === 0 ? "-" : "";
  return frac === 0 ? String(whole) : `${sign}${whole}.${frac === 1 ? "25" : frac === 2 ? "5" : "75"}`;
}

export function glyphKey(image: string, height: number, ascent: number, frame: number, opacityPct: number): string {
  const base = `${image}@${height}@${ascent}#${frame}`;
  return opacityPct === 100 ? base : `${base}~${opacityPct}`;
}

export function nextCodepoint(cp: number): number {
  const n = cp + 1;
  if (n < 0xe000) return 0xe000;
  if (n <= 0xf8ff) return n;
  if (n < 0xf0000) return 0xf0000;
  if (n <= 0xffffd) return n;
  if (n < 0x100000) return 0x100000;
  if (n <= 0x10fffd) return n;
  return -1;
}

export interface Lock { "next-codepoint": number; glyphs: Record<string, number>; spaces: Record<string, number> }

export class Allocator {
  readonly glyphs: Record<string, number>;
  readonly spaces: Record<string, number>;
  private next: number;
  private readonly used = new Set<number>();

  constructor(lock?: Lock) {
    this.glyphs = { ...(lock?.glyphs ?? {}) };
    this.spaces = { ...(lock?.spaces ?? {}) };
    this.next = Math.max(lock?.["next-codepoint"] ?? CODEPOINT_FIRST, CODEPOINT_FIRST);
    for (const cp of Object.values(this.glyphs)) this.used.add(cp);
    for (const cp of Object.values(this.spaces)) this.used.add(cp);
  }

  private take(): number {
    let cp = this.next;
    while (cp >= 0 && this.used.has(cp)) cp = nextCodepoint(cp);
    if (cp < 0) throw new Error("code points exhausted");
    this.used.add(cp);
    this.next = nextCodepoint(cp);
    return cp;
  }

  glyph(key: string): number {
    return (this.glyphs[key] ??= this.take());
  }

  space(quarters: number): number {
    return (this.spaces[spaceKey(quarters)] ??= this.take());
  }

  lock(): Lock {
    return { "next-codepoint": this.next < 0 ? 0x10fffe : this.next, glyphs: sortKeys(this.glyphs), spaces: sortKeys(this.spaces) };
  }
}

function sortKeys<T>(o: Record<string, T>): Record<string, T> {
  return Object.fromEntries(Object.entries(o).sort(([a], [b]) => (a < b ? -1 : a > b ? 1 : 0)));
}

/** The client's bitmap glyph advance. */
export function glyphAdvance(visibleWidth: number, height: number, cellHeight: number): number {
  return Math.floor(0.5 + (visibleWidth * height) / cellHeight) + 1;
}

export function textAdvance(text: string, height: number, bold: boolean): number {
  let total = 0;
  for (const ch of text) total += scaledAdvance(ch.codePointAt(0) ?? 0, height, bold);
  return total;
}

export function jsonEscape(cp: number): string {
  return String.fromCodePoint(cp).split("").map((c) => "\\u" + c.charCodeAt(0).toString(16).toUpperCase().padStart(4, "0")).join("");
}
