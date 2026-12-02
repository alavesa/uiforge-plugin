// Types mirroring schema/uiforge.schema.json (hand-written; the shared vectors keep both sides honest).
export type Anchor =
  | "TOP_LEFT" | "TOP_CENTER" | "TOP_RIGHT"
  | "CENTER_LEFT" | "CENTER" | "CENTER_RIGHT"
  | "BOTTOM_LEFT" | "BOTTOM_CENTER" | "BOTTOM_RIGHT";

export const ANCHORS: Anchor[] = ["TOP_LEFT", "TOP_CENTER", "TOP_RIGHT", "CENTER_LEFT", "CENTER", "CENTER_RIGHT",
  "BOTTOM_LEFT", "BOTTOM_CENTER", "BOTTOM_RIGHT"];

export function anchorFractions(a: Anchor): { hx: number; hy: number } {
  const hx = a.endsWith("LEFT") ? 0 : a.endsWith("RIGHT") ? 1 : 0.5;
  const hy = a.startsWith("TOP") ? 0 : a.startsWith("BOTTOM") ? 1 : 0.5;
  return { hx, hy };
}

export interface ElementBase {
  id: string;
  type: "image" | "text" | "button" | "slot" | "group";
  anchor?: Anchor;
  x?: number;
  y?: number;
  z?: number;
  visible?: boolean;
  "visible-if"?: string;
  locked?: boolean;
}

export interface ImageElement extends ElementBase {
  type: "image";
  image: string;
  width?: number;
  height?: number;
  scale?: number;
  opacity?: number;
  tint?: string;
  animation?: { "ticks-per-frame": number; loop?: boolean; "start-frame"?: number };
}

export interface TextStyle {
  text: string;
  font?: string;
  color?: string;
  shadow?: boolean;
  "shadow-color"?: string;
  bold?: boolean;
  italic?: boolean;
  align?: "left" | "center" | "right";
  "max-width"?: number;
}

export interface TextElement extends ElementBase, TextStyle {
  type: "text";
}

export interface ButtonState {
  image?: string;
  tint?: string;
  "label-color"?: string;
  sound?: { sound: string; volume?: number; pitch?: number };
  ticks?: number;
}

export interface ButtonElement extends ElementBase {
  type: "button";
  image?: string;
  width: number;
  height: number;
  scale?: number;
  opacity?: number;
  tint?: string;
  label?: TextStyle;
  states?: { hover?: ButtonState; pressed?: ButtonState; disabled?: ButtonState };
  "enabled-if"?: string;
  permission?: string;
  actions?: { click?: Action[]; "right-click"?: Action[]; hover?: Action[] };
}

export interface SlotElement extends ElementBase {
  type: "slot";
  slot: number;
  item?: { material: string; name?: string; lore?: string[]; "item-model"?: string; amount?: number };
  actions?: { click?: Action[]; "right-click"?: Action[] };
}

export interface GroupElement extends ElementBase {
  type: "group";
  children: Element[];
}

export type Element = ImageElement | TextElement | ButtonElement | SlotElement | GroupElement;

export type Action =
  | { type: "command"; command: string }
  | { type: "run-as-console"; command: string }
  | { type: "open-screen"; screen: string }
  | { type: "close" }
  | { type: "sound"; sound: string; volume?: number; pitch?: number }
  | { type: "message"; text: string };

export interface Background { image?: string; color?: string; opaque?: boolean }

export interface ScreenDoc {
  schema: 1;
  type: "screen";
  id: string;
  title?: string;
  canvas?: { width?: number; height?: number };
  carrier?: "AUTO" | "BOSSBAR" | "TITLE";
  background?: Background;
  cursor?: { image?: string; start?: "CENTER" | "LAST" };
  "close-key"?: "SWAP_HAND" | "DROP" | "NONE";
  permission?: string;
  elements: Element[];
}

export interface HudDoc {
  schema: 1;
  type: "hud";
  id: string;
  carrier?: "AUTO" | "BOSSBAR" | "ACTION_BAR" | "TITLE" | "SUBTITLE";
  priority?: number;
  "refresh-ticks"?: number;
  "visible-if"?: string;
  permission?: string;
  canvas?: { width?: number; height?: number };
  elements: Element[];
}

export type Doc = ScreenDoc | HudDoc;
export type DocKind = "screen" | "hud";

export interface ImageMeta {
  file: string;
  width?: number;
  height?: number;
  frameWidth?: number;
  frameHeight?: number;
  frames: number;
  direction: "vertical" | "horizontal";
  /** standalone mode only: data URL of the PNG */
  dataUrl?: string;
}

export function flatten(elements: Element[]): Element[] {
  const out: Element[] = [];
  for (const e of elements) {
    out.push(e);
    if (e.type === "group") out.push(...flatten(e.children));
  }
  return out;
}

export function findElement(doc: Doc, id: string): Element | undefined {
  return flatten(doc.elements).find((e) => e.id === id);
}

export function containerOf(doc: Doc, id: string): Element[] | undefined {
  const walk = (arr: Element[]): Element[] | undefined => {
    for (const e of arr) {
      if (e.id === id) return arr;
      if (e.type === "group") {
        const nested = walk(e.children);
        if (nested) return nested;
      }
    }
    return undefined;
  };
  return walk(doc.elements);
}

export function freeId(doc: Doc, base: string): string {
  const ids = new Set(flatten(doc.elements).map((e) => e.id));
  let candidate = base;
  let n = 2;
  while (ids.has(candidate)) candidate = `${base}_${n++}`;
  return candidate;
}

export function clone<T>(v: T): T {
  return JSON.parse(JSON.stringify(v)) as T;
}
