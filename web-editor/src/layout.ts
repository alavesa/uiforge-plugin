// Port of core's LayoutEngine, HitTester and CarrierGeometry. Verified against schema/layout-vectors.json.
import { textWidth, LINE_HEIGHT } from "./fonts";
import { anchorFractions, type Anchor, type Element } from "./model";

export interface Viewport { width: number; height: number }
export type Vertical = "TOP" | "CENTER" | "BOTTOM";
export interface Size { width: number; height: number }

export interface Placed {
  element: Element;
  x: number;
  y: number;
  width: number;
  height: number;
  z: number;
  exactX: boolean;
  exactY: boolean;
  scale: number;
  group?: string;
  order: number;
}

export function quantize(scale: number, steps: number[]): number {
  const sorted = [...steps].sort((a, b) => a - b);
  let best = sorted[0] ?? 1;
  let bestDistance = Math.abs(scale - best);
  for (const s of sorted) {
    const d = Math.abs(scale - s);
    if (d < bestDistance - 1e-9) {
      best = s;
      bestDistance = d;
    }
  }
  return best;
}

/** Java's Math.round: floor(x + 0.5). */
function jround(v: number): number {
  return Math.floor(v + 0.5);
}

export function verticalExact(vertical: Vertical, anchor: Anchor): boolean {
  const { hy } = anchorFractions(anchor);
  return vertical === "TOP" ? hy === 0 : vertical === "CENTER" ? hy === 0.5 : hy === 1;
}

export function imageSize(natural: Size | undefined, width: number | undefined, height: number | undefined, scale: number): Size {
  if (width !== undefined && height !== undefined) return { width, height };
  if (!natural) return { width: width ?? 0, height: height ?? 0 };
  const nw = natural.width;
  const nh = natural.height;
  if (width !== undefined) return { width, height: Math.max(1, jround((width * nh) / nw)) };
  if (height !== undefined) return { width: Math.max(1, jround((height * nw) / nh)), height };
  return { width: Math.max(1, jround(nw * scale)), height: Math.max(1, jround(nh * scale)) };
}

export function layout(elements: Element[], viewport: Viewport, vertical: Vertical,
                       imageSizes: (key: string) => Size | undefined, scaleSteps: number[]): Placed[] {
  const out: Placed[] = [];
  const order = { n: 0 };
  const place = (list: Element[], px: number, py: number, pw: number, ph: number, baseZ: number,
                 parentExactX: boolean, parentExactY: boolean, group: string | undefined): void => {
    for (const e of list) {
      if (e.visible === false) {
        order.n++;
        continue;
      }
      const anchor = e.anchor ?? "CENTER";
      const { hx, hy } = anchorFractions(anchor);
      const ax = px + pw * hx + (e.x ?? 0);
      const ay = py + ph * hy + (e.y ?? 0);
      const exactX = parentExactX && (pw === 0 || hx === 0.5);
      const exactY = parentExactY && (ph === 0 || verticalExact(vertical, anchor));
      const z = baseZ + (e.z ?? 0);
      if (e.type === "group") {
        order.n++;
        place(e.children, ax, ay, 0, 0, z, exactX, exactY, e.id);
        continue;
      }
      let scale = 1;
      let size: Size;
      let ownHx = hx;
      switch (e.type) {
        case "image":
          scale = quantize(e.scale ?? 1, scaleSteps);
          size = imageSize(imageSizes(e.image), e.width, e.height, scale);
          break;
        case "button":
          scale = quantize(e.scale ?? 1, scaleSteps);
          size = { width: e.width, height: e.height };
          break;
        case "text": {
          let w = textWidth(e.text, e.bold ?? false);
          if (e["max-width"] !== undefined) w = Math.min(w, e["max-width"]);
          size = { width: w, height: LINE_HEIGHT };
          const align = e.align ?? "center";
          ownHx = align === "left" ? 0 : align === "right" ? 1 : 0.5;
          break;
        }
        case "slot":
          size = { width: 18, height: 18 };
          break;
      }
      const left = jround(ax - size.width * ownHx);
      const top = jround(ay - size.height * hy);
      const placed: Placed = { element: e, x: left, y: top, width: size.width, height: size.height, z, exactX, exactY, scale,
        order: order.n++ };
      if (group !== undefined) placed.group = group;
      out.push(placed);
    }
  };
  place(elements, 0, 0, viewport.width, viewport.height, 0, true, true, undefined);
  out.sort((a, b) => a.z - b.z || a.order - b.order);
  return out;
}

export function hit(placed: Placed[], x: number, y: number, skipLocked: boolean): Placed | undefined {
  let best: Placed | undefined;
  for (const p of placed) {
    if (skipLocked && p.element.locked) continue;
    if (x >= p.x && y >= p.y && x < p.x + p.width && y < p.y + p.height) best = p;
  }
  return best;
}

/** Window pixels -> GUI viewport, replicating Window.calculateScale (0 = auto). */
export function viewportForWindow(pixelWidth: number, pixelHeight: number, guiScale: number): Viewport & { scale: number } {
  let scale = 1;
  while (scale !== guiScale && Math.floor(pixelWidth / (scale + 1)) >= 320 && Math.floor(pixelHeight / (scale + 1)) >= 240) scale++;
  return { width: Math.ceil(pixelWidth / scale), height: Math.ceil(pixelHeight / scale), scale };
}

export const CARRIER = { bossBarFirstY: 12, bossBarStep: 19, bossBarNameOffset: 9, actionBarBottomOffset: 68 };

export function carrierOriginY(carrier: "BOSSBAR" | "ACTION_BAR" | "TITLE" | "SUBTITLE", vp: Viewport, slot = 0): { y: number; scale: number } {
  switch (carrier) {
    case "BOSSBAR": return { y: CARRIER.bossBarFirstY + CARRIER.bossBarStep * slot - CARRIER.bossBarNameOffset, scale: 1 };
    case "ACTION_BAR": return { y: vp.height - CARRIER.actionBarBottomOffset, scale: 1 };
    case "TITLE": return { y: Math.floor(vp.height / 2) - 40, scale: 4 };
    case "SUBTITLE": return { y: Math.floor(vp.height / 2) + 10, scale: 2 };
  }
}
