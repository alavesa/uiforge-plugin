// The design canvas: renders the simulated viewport, elements, selection handles, guides, rulers and grid, and
// turns pointer input into store mutations (move, resize, marquee, pan, zoom).
import { hit, layout, type Placed, type Viewport } from "./layout";
import { textWidth } from "./fonts";
import { containerOf, flatten, type Doc, type Element } from "./model";
import type { Store } from "./store";

export interface ImageSource { image(key: string): HTMLImageElement | undefined; size(key: string): { width: number; height: number } | undefined }

type Handle = "nw" | "n" | "ne" | "e" | "se" | "s" | "sw" | "w";

interface Drag {
  kind: "move" | "resize" | "marquee" | "pan";
  startX: number;
  startY: number;
  lastX: number;
  lastY: number;
  handle?: Handle;
  start?: Map<string, { x: number; y: number; w: number; h: number; scale: number }>;
  snapshotTaken?: boolean;
}

export class Canvas {
  readonly el: HTMLCanvasElement;
  private readonly ctx: CanvasRenderingContext2D;
  viewport: Viewport = { width: 427, height: 240 };
  vertical: "TOP" | "CENTER" | "BOTTOM" = "TOP";
  zoom = 2;
  panX = 40;
  panY = 40;
  showGrid = true;
  snap = true;
  smartGuides = true;
  buttonState: "normal" | "hover" | "pressed" = "normal";
  frameTick = 0;
  placed: Placed[] = [];
  private drag: Drag | null = null;
  private marquee: { x: number; y: number; w: number; h: number } | null = null;
  private guides: { x?: number; y?: number }[] = [];
  private hover: string | null = null;

  constructor(private readonly store: Store, private readonly images: ImageSource) {
    this.el = document.createElement("canvas");
    this.el.className = "design";
    this.el.tabIndex = 0;
    this.el.setAttribute("role", "img");
    this.el.setAttribute("aria-label", "Design canvas");
    this.ctx = this.el.getContext("2d")!;
    this.el.addEventListener("pointerdown", (e) => this.onDown(e));
    this.el.addEventListener("pointermove", (e) => this.onMove(e));
    this.el.addEventListener("pointerup", (e) => this.onUp(e));
    this.el.addEventListener("pointercancel", (e) => this.onUp(e));
    this.el.addEventListener("wheel", (e) => this.onWheel(e), { passive: false });
    this.el.addEventListener("dblclick", () => this.fit());
    new ResizeObserver(() => this.render()).observe(this.el);
  }

  gridSize(): number {
    return this.store.settings.grid;
  }

  // --- coordinates -----------------------------------------------------------------------------------------------
  private toCanvas(clientX: number, clientY: number): { x: number; y: number } {
    const r = this.el.getBoundingClientRect();
    return { x: (clientX - r.left - this.panX) / this.zoom, y: (clientY - r.top - this.panY) / this.zoom };
  }

  fit(): void {
    const r = this.el.getBoundingClientRect();
    const z = Math.max(0.5, Math.min(6, Math.floor(Math.min((r.width - 60) / this.viewport.width, (r.height - 60) / this.viewport.height) * 2) / 2));
    this.zoom = z;
    this.panX = Math.floor((r.width - this.viewport.width * z) / 2);
    this.panY = Math.floor((r.height - this.viewport.height * z) / 2);
    this.render();
  }

  // --- layout ----------------------------------------------------------------------------------------------------
  relayout(): void {
    const st = this.store.currentDoc();
    if (!st) {
      this.placed = [];
      return;
    }
    this.placed = layout(st.doc.elements, this.viewport, this.vertical, (k) => this.images.size(k), this.store.settings.scaleSteps);
  }

  placedOf(id: string): Placed | undefined {
    return this.placed.find((p) => p.element.id === id);
  }

  // --- rendering -------------------------------------------------------------------------------------------------
  render(): void {
    const r = this.el.getBoundingClientRect();
    const dpr = window.devicePixelRatio || 1;
    if (this.el.width !== Math.floor(r.width * dpr) || this.el.height !== Math.floor(r.height * dpr)) {
      this.el.width = Math.floor(r.width * dpr);
      this.el.height = Math.floor(r.height * dpr);
    }
    const ctx = this.ctx;
    ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
    ctx.imageSmoothingEnabled = false;
    const dark = matchMedia("(prefers-color-scheme: dark)").matches && document.documentElement.dataset["theme"] !== "light"
      || document.documentElement.dataset["theme"] === "dark";
    ctx.fillStyle = dark ? "#14151a" : "#dfe2e8";
    ctx.fillRect(0, 0, r.width, r.height);
    this.relayout();
    const st = this.store.currentDoc();
    ctx.save();
    ctx.translate(this.panX, this.panY);
    ctx.scale(this.zoom, this.zoom);
    // viewport
    ctx.fillStyle = "#3b8ad9";
    ctx.fillRect(0, 0, this.viewport.width, this.viewport.height);
    const bg = st?.doc.type === "screen" ? st.doc.background : undefined;
    if (bg?.color || bg?.opaque) {
      const c = bg.color ?? "#FF000000";
      const a = parseInt(c.slice(1, 3), 16) / 255;
      ctx.globalAlpha = a;
      ctx.fillStyle = "#" + c.slice(3);
      ctx.fillRect(0, 0, this.viewport.width, this.viewport.height);
      ctx.globalAlpha = 1;
    }
    if (bg?.image) {
      const img = this.images.image(bg.image);
      const sz = this.images.size(bg.image);
      if (img && sz) ctx.drawImage(img, 0, 0, sz.width, sz.height, (this.viewport.width - sz.width) / 2, (this.viewport.height - sz.height) / 2, sz.width, sz.height);
    }
    if (this.showGrid) {
      ctx.strokeStyle = "rgba(255,255,255,0.08)";
      ctx.lineWidth = 1 / this.zoom;
      const g = this.gridSize();
      ctx.beginPath();
      for (let x = g; x < this.viewport.width; x += g) { ctx.moveTo(x, 0); ctx.lineTo(x, this.viewport.height); }
      for (let y = g; y < this.viewport.height; y += g) { ctx.moveTo(0, y); ctx.lineTo(this.viewport.width, y); }
      ctx.stroke();
    }
    for (const p of this.placed) this.drawElement(ctx, p);
    // selection
    for (const id of this.store.selection) {
      const p = this.placedOf(id);
      if (!p) continue;
      ctx.strokeStyle = p.exactX && p.exactY ? "#FFD166" : "#FF8C42";
      ctx.lineWidth = 1 / this.zoom;
      if (!(p.exactX && p.exactY)) ctx.setLineDash([3 / this.zoom, 2 / this.zoom]);
      ctx.strokeRect(p.x - 0.5 / this.zoom, p.y - 0.5 / this.zoom, p.width + 1 / this.zoom, p.height + 1 / this.zoom);
      ctx.setLineDash([]);
      if (this.store.selection.length === 1 && (p.element.type === "button" || p.element.type === "image")) {
        for (const [h, cx, cy] of this.handles(p)) {
          ctx.fillStyle = "#ffffff";
          ctx.strokeStyle = "#1f2026";
          const s = 5 / this.zoom;
          ctx.fillRect(cx - s / 2, cy - s / 2, s, s);
          ctx.strokeRect(cx - s / 2, cy - s / 2, s, s);
          void h;
        }
      }
    }
    if (this.hover && !this.store.selection.includes(this.hover)) {
      const p = this.placedOf(this.hover);
      if (p) {
        ctx.strokeStyle = "rgba(255,255,255,0.6)";
        ctx.lineWidth = 1 / this.zoom;
        ctx.strokeRect(p.x, p.y, p.width, p.height);
      }
    }
    for (const g of this.guides) {
      ctx.strokeStyle = "#ff4fa3";
      ctx.lineWidth = 1 / this.zoom;
      ctx.beginPath();
      if (g.x !== undefined) { ctx.moveTo(g.x, -1000); ctx.lineTo(g.x, 1000); }
      if (g.y !== undefined) { ctx.moveTo(-1000, g.y); ctx.lineTo(1000, g.y); }
      ctx.stroke();
    }
    if (this.marquee) {
      ctx.fillStyle = "rgba(107,156,255,0.15)";
      ctx.strokeStyle = "#6b9cff";
      ctx.lineWidth = 1 / this.zoom;
      ctx.fillRect(this.marquee.x, this.marquee.y, this.marquee.w, this.marquee.h);
      ctx.strokeRect(this.marquee.x, this.marquee.y, this.marquee.w, this.marquee.h);
    }
    ctx.restore();
    this.drawRulers(ctx, r.width, r.height, dark);
  }

  private handles(p: Placed): [Handle, number, number][] {
    const x0 = p.x, y0 = p.y, x1 = p.x + p.width, y1 = p.y + p.height, xm = (x0 + x1) / 2, ym = (y0 + y1) / 2;
    return [["nw", x0, y0], ["n", xm, y0], ["ne", x1, y0], ["e", x1, ym], ["se", x1, y1], ["s", xm, y1], ["sw", x0, y1], ["w", x0, ym]];
  }

  private drawElement(ctx: CanvasRenderingContext2D, p: Placed): void {
    const e = p.element;
    switch (e.type) {
      case "image": {
        const key = e.image;
        const img = this.images.image(key);
        const sz = this.images.size(key);
        ctx.globalAlpha = e.opacity ?? 1;
        if (img && sz) {
          const meta = this.store.images[key];
          const frames = meta?.frames ?? 1;
          let frame = 0;
          if (e.animation && frames > 1) {
            const step = Math.floor(this.frameTick / e.animation["ticks-per-frame"]) + (e.animation["start-frame"] ?? 0);
            frame = e.animation.loop === false ? Math.min(step, frames - 1) : step % frames;
          }
          const vertical = (meta?.direction ?? "vertical") === "vertical";
          const sx = vertical ? 0 : frame * sz.width;
          const sy = vertical ? frame * sz.height : 0;
          if (sz.width === 1 && p.width > 1) {
            // one-pixel-wide images repeat horizontally (core rule)
            ctx.drawImage(img, sx, sy, 1, sz.height, p.x, p.y, p.width, p.height);
          } else {
            ctx.drawImage(img, sx, sy, sz.width, sz.height, p.x, p.y, p.width, p.height);
          }
          if (e.tint) this.tint(ctx, p, e.tint);
        } else {
          ctx.fillStyle = "rgba(255,0,255,0.35)";
          ctx.fillRect(p.x, p.y, p.width, p.height);
          ctx.strokeStyle = "#ff00ff";
          ctx.lineWidth = 1 / this.zoom;
          ctx.strokeRect(p.x, p.y, p.width, p.height);
        }
        ctx.globalAlpha = 1;
        break;
      }
      case "button": {
        const state = this.buttonState;
        const img = (state !== "normal" ? e.states?.[state]?.image : undefined) ?? e.image;
        const tint = (state !== "normal" ? e.states?.[state]?.tint : undefined) ?? e.tint;
        ctx.globalAlpha = e.opacity ?? 1;
        if (img && this.images.image(img)) {
          ctx.drawImage(this.images.image(img)!, p.x, p.y, p.width, p.height);
          if (tint) this.tint(ctx, p, tint);
        } else {
          ctx.fillStyle = state === "pressed" ? "#8c929f" : state === "hover" ? "#dde2f0" : "#bec4d2";
          ctx.fillRect(p.x, p.y, p.width, p.height);
          ctx.strokeStyle = "#5a6070";
          ctx.lineWidth = 1 / this.zoom;
          ctx.strokeRect(p.x + 0.5 / this.zoom, p.y + 0.5 / this.zoom, p.width - 1 / this.zoom, p.height - 1 / this.zoom);
        }
        ctx.globalAlpha = 1;
        if (e.label) {
          const color = (state !== "normal" ? e.states?.[state]?.["label-color"] : undefined) ?? e.label.color ?? "#FFFFFF";
          this.drawText(ctx, e.label.text, p.x + (p.width - textWidth(e.label.text, e.label.bold ?? false)) / 2, p.y + (p.height - 8) / 2, color, e.label.bold ?? false);
        }
        break;
      }
      case "text":
        this.drawText(ctx, e.text, p.x, p.y, e.color ?? "#FFFFFF", e.bold ?? false);
        break;
      case "slot":
        ctx.fillStyle = "rgba(0,0,0,0.5)";
        ctx.fillRect(p.x, p.y, p.width, p.height);
        ctx.strokeStyle = "#8b8b8b";
        ctx.lineWidth = 1 / this.zoom;
        ctx.strokeRect(p.x, p.y, p.width, p.height);
        break;
      case "group":
        break;
    }
  }

  private tint(ctx: CanvasRenderingContext2D, p: Placed, hex: string): void {
    ctx.save();
    ctx.globalCompositeOperation = "multiply";
    ctx.fillStyle = hex;
    ctx.fillRect(p.x, p.y, p.width, p.height);
    ctx.restore();
  }

  /** Text approximation: the layout box uses the vanilla widths; glyphs are drawn with a pixel-ish fallback font. */
  private drawText(ctx: CanvasRenderingContext2D, text: string, x: number, y: number, color: string, bold: boolean): void {
    ctx.save();
    ctx.font = `${bold ? "bold " : ""}8px "Minecraftia", "Press Start 2P", ui-monospace, monospace`;
    ctx.textBaseline = "top";
    ctx.fillStyle = color;
    let cx = x;
    for (const ch of text) {
      const w = textWidth(ch, bold);
      ctx.fillText(ch, cx, y + 1, Math.max(1, w - 1));
      cx += w;
    }
    ctx.restore();
  }

  private drawRulers(ctx: CanvasRenderingContext2D, w: number, h: number, dark: boolean): void {
    ctx.save();
    ctx.fillStyle = dark ? "#1f2026" : "#ffffff";
    ctx.fillRect(0, 0, w, 16);
    ctx.fillRect(0, 0, 16, h);
    ctx.fillStyle = dark ? "#a0a3ad" : "#5c5f6b";
    ctx.font = "9px system-ui";
    ctx.textBaseline = "top";
    const step = this.zoom >= 3 ? 10 : this.zoom >= 1.5 ? 20 : 50;
    for (let gx = 0; gx <= this.viewport.width; gx += step) {
      const sx = this.panX + gx * this.zoom;
      if (sx < 16 || sx > w) continue;
      ctx.fillRect(sx, 10, 1, 6);
      ctx.fillText(String(gx), sx + 2, 1);
    }
    for (let gy = 0; gy <= this.viewport.height; gy += step) {
      const sy = this.panY + gy * this.zoom;
      if (sy < 16 || sy > h) continue;
      ctx.fillRect(10, sy, 6, 1);
      ctx.save();
      ctx.translate(1, sy + 2);
      ctx.rotate(-Math.PI / 2);
      ctx.fillText(String(gy), -ctx.measureText(String(gy)).width, 0);
      ctx.restore();
    }
    ctx.restore();
  }

  // --- interaction -----------------------------------------------------------------------------------------------
  private onDown(e: PointerEvent): void {
    this.el.setPointerCapture(e.pointerId);
    this.el.focus();
    const { x, y } = this.toCanvas(e.clientX, e.clientY);
    if (e.button === 1 || (e.button === 0 && e.altKey)) {
      this.drag = { kind: "pan", startX: e.clientX, startY: e.clientY, lastX: e.clientX, lastY: e.clientY };
      return;
    }
    if (e.button !== 0) return;
    const sel = this.store.selection;
    if (sel.length === 1) {
      const p = this.placedOf(sel[0]!);
      if (p && (p.element.type === "button" || p.element.type === "image")) {
        for (const [h, cx, cy] of this.handles(p)) {
          if (Math.abs(x - cx) * this.zoom <= 5 && Math.abs(y - cy) * this.zoom <= 5) {
            this.drag = { kind: "resize", handle: h, startX: x, startY: y, lastX: x, lastY: y, start: this.snapshotSelection() };
            return;
          }
        }
      }
    }
    const target = hit(this.placed, x, y, true);
    if (!target) {
      if (!e.shiftKey) this.store.select([]);
      this.drag = { kind: "marquee", startX: x, startY: y, lastX: x, lastY: y };
      return;
    }
    const id = target.element.id;
    if (e.shiftKey) {
      this.store.select(sel.includes(id) ? sel.filter((s) => s !== id) : [...sel, id]);
    } else if (!sel.includes(id)) {
      this.store.select([id]);
    }
    this.drag = { kind: "move", startX: x, startY: y, lastX: x, lastY: y, start: this.snapshotSelection() };
  }

  private snapshotSelection(): Map<string, { x: number; y: number; w: number; h: number; scale: number }> {
    const m = new Map<string, { x: number; y: number; w: number; h: number; scale: number }>();
    const st = this.store.currentDoc();
    if (!st) return m;
    for (const id of this.store.selection) {
      const el = flatten(st.doc.elements).find((el2) => el2.id === id);
      const p = this.placedOf(id);
      if (el && p) m.set(id, { x: el.x ?? 0, y: el.y ?? 0, w: p.width, h: p.height, scale: p.scale });
    }
    return m;
  }

  private onMove(e: PointerEvent): void {
    const { x, y } = this.toCanvas(e.clientX, e.clientY);
    if (!this.drag) {
      const h = hit(this.placed, x, y, true);
      const id = h?.element.id ?? null;
      if (id !== this.hover) {
        this.hover = id;
        this.render();
      }
      this.el.style.cursor = h ? "move" : "default";
      return;
    }
    const d = this.drag;
    switch (d.kind) {
      case "pan":
        this.panX += e.clientX - d.lastX;
        this.panY += e.clientY - d.lastY;
        d.lastX = e.clientX;
        d.lastY = e.clientY;
        this.render();
        return;
      case "marquee":
        this.marquee = { x: Math.min(d.startX, x), y: Math.min(d.startY, y), w: Math.abs(x - d.startX), h: Math.abs(y - d.startY) };
        this.render();
        return;
      case "move":
        this.applyMove(x - d.startX, y - d.startY, d, e.shiftKey);
        return;
      case "resize":
        this.applyResize(x, y, d, e.shiftKey);
        return;
    }
  }

  private snapDelta(v: number, fine: boolean): number {
    if (!this.snap || fine) return Math.round(v);
    const g = this.gridSize();
    return Math.round(v / g) * g;
  }

  private applyMove(dx: number, dy: number, d: Drag, fine: boolean): void {
    if (!d.start) return;
    let sdx = this.snapDelta(dx, fine);
    let sdy = this.snapDelta(dy, fine);
    this.guides = [];
    // smart guides: snap the primary element's edges/centre to other elements' edges/centre within 3 px
    if (this.smartGuides && !fine && this.store.selection.length === 1) {
      const id = this.store.selection[0]!;
      const p = this.placedOf(id);
      if (p) {
        const others = this.placed.filter((o) => o.element.id !== id);
        const candX = [p.x + dx, p.x + dx + p.width / 2, p.x + dx + p.width];
        const candY = [p.y + dy, p.y + dy + p.height / 2, p.y + dy + p.height];
        let bestX: { dist: number; shift: number; line: number } | null = null;
        let bestY: { dist: number; shift: number; line: number } | null = null;
        const edgesX = [this.viewport.width / 2, 0, this.viewport.width];
        const edgesY = [this.viewport.height / 2, 0, this.viewport.height];
        for (const o of others) { edgesX.push(o.x, o.x + o.width / 2, o.x + o.width); edgesY.push(o.y, o.y + o.height / 2, o.y + o.height); }
        for (const c of candX) for (const ex of edgesX) { const dist = Math.abs(c - ex); if (dist <= 3 && (!bestX || dist < bestX.dist)) bestX = { dist, shift: ex - c, line: ex }; }
        for (const c of candY) for (const ey of edgesY) { const dist = Math.abs(c - ey); if (dist <= 3 && (!bestY || dist < bestY.dist)) bestY = { dist, shift: ey - c, line: ey }; }
        if (bestX) { sdx = Math.round(dx + bestX.shift); this.guides.push({ x: bestX.line }); }
        if (bestY) { sdy = Math.round(dy + bestY.shift); this.guides.push({ y: bestY.line }); }
      }
    }
    const start = d.start;
    this.store.mutate((doc) => {
      for (const [id, s] of start) {
        const el = flatten(doc.elements).find((el2) => el2.id === id);
        if (!el) continue;
        el.x = s.x + sdx;
        el.y = s.y + sdy;
      }
    });
    if (sdx === 0 && sdy === 0) this.render();
  }

  private applyResize(x: number, y: number, d: Drag, fine: boolean): void {
    const id = this.store.selection[0];
    if (!id || !d.start || !d.handle) return;
    const s = d.start.get(id);
    const p = this.placedOf(id);
    if (!s || !p) return;
    const h = d.handle;
    let dx = x - d.startX;
    let dy = y - d.startY;
    dx = this.snapDelta(dx, fine);
    dy = this.snapDelta(dy, fine);
    let w = s.w, hh = s.h;
    if (h.includes("e")) w = Math.max(1, s.w + dx);
    if (h.includes("w")) w = Math.max(1, s.w - dx);
    if (h.includes("s")) hh = Math.max(1, s.h + dy);
    if (h.includes("n")) hh = Math.max(1, s.h - dy);
    this.store.mutate((doc) => {
      const el = flatten(doc.elements).find((el2) => el2.id === id);
      if (!el) return;
      if (el.type === "button") {
        el.width = w;
        el.height = hh;
      } else if (el.type === "image") {
        const natural = this.images.size(el.image);
        if (natural) {
          // images keep their aspect: pick the nearest scale step for the dragged height
          const wanted = (h === "e" || h === "w") ? w / natural.width : hh / natural.height;
          const steps = this.store.settings.scaleSteps;
          let best = steps[0] ?? 1;
          for (const st of steps) if (Math.abs(st - wanted) < Math.abs(best - wanted)) best = st;
          el.scale = best;
          delete el.width;
          delete el.height;
        }
      }
      // keep the anchor-side edge where it was for west/north handles
      if (h.includes("w")) el.x = (el.x ?? 0) + (s.w - w) * (1 - this.hx(el));
      if (h.includes("n")) el.y = (el.y ?? 0) + (s.h - hh) * (1 - this.hy(el));
    });
  }

  private hx(el: Element): number {
    const a = el.anchor ?? "CENTER";
    return a.endsWith("LEFT") ? 0 : a.endsWith("RIGHT") ? 1 : 0.5;
  }

  private hy(el: Element): number {
    const a = el.anchor ?? "CENTER";
    return a.startsWith("TOP") ? 0 : a.startsWith("BOTTOM") ? 1 : 0.5;
  }

  private onUp(e: PointerEvent): void {
    const d = this.drag;
    this.drag = null;
    this.guides = [];
    if (!d) return;
    if (d.kind === "marquee" && this.marquee) {
      const m = this.marquee;
      this.marquee = null;
      const inside = this.placed.filter((p) => !p.element.locked && p.x >= m.x && p.y >= m.y && p.x + p.width <= m.x + m.w && p.y + p.height <= m.y + m.h)
        .map((p) => p.element.id);
      if (m.w > 2 || m.h > 2) this.store.select(e.shiftKey ? [...new Set([...this.store.selection, ...inside])] : inside);
    }
    this.render();
  }

  private onWheel(e: WheelEvent): void {
    e.preventDefault();
    if (e.ctrlKey || e.metaKey) {
      const { x, y } = this.toCanvas(e.clientX, e.clientY);
      const factor = e.deltaY < 0 ? 1.25 : 0.8;
      const nz = Math.max(0.25, Math.min(12, this.zoom * factor));
      // keep the point under the cursor fixed
      const r = this.el.getBoundingClientRect();
      this.panX = e.clientX - r.left - x * nz;
      this.panY = e.clientY - r.top - y * nz;
      this.zoom = nz;
    } else {
      this.panX -= e.deltaX;
      this.panY -= e.deltaY;
    }
    this.render();
  }

  /** Nudges the selection with the keyboard. */
  nudge(dx: number, dy: number): void {
    if (this.store.selection.length === 0) return;
    const sel = new Set(this.store.selection);
    this.store.mutate((doc) => {
      for (const el of flatten(doc.elements)) {
        if (sel.has(el.id)) {
          el.x = (el.x ?? 0) + dx;
          el.y = (el.y ?? 0) + dy;
        }
      }
    });
  }

  /** Align / distribute the selection in viewport space. */
  align(mode: "left" | "hcenter" | "right" | "top" | "vcenter" | "bottom" | "hdist" | "vdist"): void {
    const sel = this.store.selection.map((id) => this.placedOf(id)).filter((p): p is Placed => !!p);
    if (sel.length < 2) return;
    const minX = Math.min(...sel.map((p) => p.x)), maxX = Math.max(...sel.map((p) => p.x + p.width));
    const minY = Math.min(...sel.map((p) => p.y)), maxY = Math.max(...sel.map((p) => p.y + p.height));
    const shifts = new Map<string, { dx: number; dy: number }>();
    const sortedX = [...sel].sort((a, b) => a.x - b.x);
    const sortedY = [...sel].sort((a, b) => a.y - b.y);
    for (const p of sel) {
      let dx = 0, dy = 0;
      switch (mode) {
        case "left": dx = minX - p.x; break;
        case "right": dx = maxX - (p.x + p.width); break;
        case "hcenter": dx = (minX + maxX) / 2 - (p.x + p.width / 2); break;
        case "top": dy = minY - p.y; break;
        case "bottom": dy = maxY - (p.y + p.height); break;
        case "vcenter": dy = (minY + maxY) / 2 - (p.y + p.height / 2); break;
        case "hdist": {
          const total = sel.reduce((a, q) => a + q.width, 0);
          const gap = (maxX - minX - total) / (sel.length - 1);
          let cx = minX;
          for (const q of sortedX) { if (q === p) dx = cx - p.x; cx += q.width + gap; }
          break;
        }
        case "vdist": {
          const total = sel.reduce((a, q) => a + q.height, 0);
          const gap = (maxY - minY - total) / (sel.length - 1);
          let cy = minY;
          for (const q of sortedY) { if (q === p) dy = cy - p.y; cy += q.height + gap; }
          break;
        }
      }
      shifts.set(p.element.id, { dx: Math.round(dx), dy: Math.round(dy) });
    }
    this.store.mutate((doc) => {
      for (const el of flatten(doc.elements)) {
        const s = shifts.get(el.id);
        if (s) { el.x = (el.x ?? 0) + s.dx; el.y = (el.y ?? 0) + s.dy; }
      }
    });
  }

  /** Removes a selected element from its container (used by delete). */
  static remove(doc: Doc, id: string): void {
    const arr = containerOf(doc, id);
    if (!arr) return;
    const i = arr.findIndex((e) => e.id === id);
    if (i >= 0) arr.splice(i, 1);
  }
}
