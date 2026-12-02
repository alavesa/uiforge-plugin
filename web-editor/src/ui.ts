// Panels and toolbar: document tabs, layers, properties (schema-validated), image library, simulator, templates,
// preview and export. Plain DOM; every panel re-renders from the store on change.
import { Api, Sync, type WsMessage } from "./api";
import { Canvas } from "./canvas";
import { exportProject, download } from "./export";
import { viewportForWindow } from "./layout";
import { ANCHORS, clone, containerOf, findElement, flatten, freeId, type Action, type Anchor, type Doc, type DocKind, type Element } from "./model";
import type { Store } from "./store";
import { TEMPLATES } from "./templates";
import { validate } from "./validate";

export interface Env { store: Store; canvas: Canvas; api: Api | null; sync: Sync | null; imageUrl: (key: string) => string; imageCache: Map<string, HTMLImageElement> }

const PRESETS: { name: string; w: number; h: number; scale: number }[] = [
  { name: "1280x720 auto", w: 1280, h: 720, scale: 0 }, { name: "1920x1080 auto", w: 1920, h: 1080, scale: 0 },
  { name: "1920x1080 @2", w: 1920, h: 1080, scale: 2 }, { name: "1920x1080 @3", w: 1920, h: 1080, scale: 3 },
  { name: "2560x1440 auto", w: 2560, h: 1440, scale: 0 }, { name: "3840x2160 auto", w: 3840, h: 2160, scale: 0 },
  { name: "854x480 auto", w: 854, h: 480, scale: 0 }, { name: "canvas 320x180", w: 320, h: 180, scale: 1 },
];

function el<K extends keyof HTMLElementTagNameMap>(tag: K, attrs: Record<string, string> = {}, ...children: (Node | string)[]): HTMLElementTagNameMap[K] {
  const e = document.createElement(tag);
  for (const [k, v] of Object.entries(attrs)) {
    if (k === "class") e.className = v;
    else if (k === "text") e.textContent = v;
    else e.setAttribute(k, v);
  }
  e.append(...children);
  return e;
}

function button(label: string, onClick: () => void, title?: string): HTMLButtonElement {
  const b = el("button", { type: "button", text: label });
  if (title) b.title = title;
  b.addEventListener("click", onClick);
  return b;
}

export class Ui {
  readonly root: HTMLElement;
  private readonly status: HTMLElement;
  private readonly left: HTMLElement;
  private readonly right: HTMLElement;
  private readonly toolbar: HTMLElement;
  private readonly problems: HTMLElement;
  private clipboard: Element[] = [];
  private previewPlayer = "";
  private previewState = "";
  private syncState = "";

  constructor(private readonly env: Env) {
    this.root = el("div", { class: "app" });
    this.toolbar = el("header", { class: "toolbar", role: "toolbar", "aria-label": "Editor toolbar" });
    this.left = el("aside", { class: "panel left", "aria-label": "Documents and layers" });
    this.right = el("aside", { class: "panel right", "aria-label": "Properties" });
    this.status = el("footer", { class: "status", role: "status" });
    this.problems = el("div", { class: "problems" });
    const main = el("main", { class: "canvas-wrap" }, env.canvas.el);
    this.root.append(this.toolbar, this.left, main, this.right, this.status);
    env.store.subscribe(() => this.render());
    window.addEventListener("keydown", (e) => this.onKey(e));
    if (env.sync) {
      env.sync.onStatus = (s) => { this.syncState = s; this.renderStatus(); };
      env.sync.onMessage = (m) => this.onSync(m);
    }
    this.render();
  }

  // --- rendering -----------------------------------------------------------------------------------------------------
  render(): void {
    this.renderToolbar();
    this.renderLeft();
    this.renderRight();
    this.renderStatus();
    this.env.canvas.render();
  }

  private renderToolbar(): void {
    const { store, canvas } = this.env;
    const st = store.currentDoc();
    const t = this.toolbar;
    t.replaceChildren();
    const group = (label: string, ...nodes: Node[]) => { const g = el("div", { class: "group", role: "group", "aria-label": label }); g.append(...nodes); return g; };
    t.append(group("Document",
      button("New screen", () => this.newDocument("screen"), "Create a screen (N)"),
      button("New HUD", () => this.newDocument("hud")),
      button("Templates", () => this.templates()),
      button(st?.dirty ? "Save *" : "Save", () => this.save(), "Ctrl+S"),
      button("Download project", () => this.export(), "Zip with YAML, images, pack")));
    t.append(group("Edit",
      button("Undo", () => store.undo(), "Ctrl+Z"), button("Redo", () => store.redo(), "Ctrl+Shift+Z"),
      button("Add image", () => this.add("image")), button("Add text", () => this.add("text")), button("Add button", () => this.add("button")),
      button("Duplicate", () => this.duplicate(), "Ctrl+D"), button("Delete", () => this.remove(), "Delete")));
    t.append(group("Align",
      button("⇤", () => canvas.align("left"), "Align left"), button("↔", () => canvas.align("hcenter"), "Align centres"),
      button("⇥", () => canvas.align("right"), "Align right"), button("⤒", () => canvas.align("top"), "Align top"),
      button("↕", () => canvas.align("vcenter"), "Align middles"), button("⤓", () => canvas.align("bottom"), "Align bottom"),
      button("⋯", () => canvas.align("hdist"), "Distribute horizontally"), button("⋮", () => canvas.align("vdist"), "Distribute vertically")));
    const sim = el("select", { "aria-label": "GUI scale simulator" });
    for (const p of PRESETS) {
      const o = el("option", { value: p.name, text: p.name });
      sim.append(o);
    }
    sim.value = this.simPreset;
    sim.addEventListener("change", () => this.setSim(sim.value));
    const grid = button(canvas.showGrid ? "Grid: on" : "Grid: off", () => { canvas.showGrid = !canvas.showGrid; this.render(); });
    const snap = button(canvas.snap ? "Snap: on" : "Snap: off", () => { canvas.snap = !canvas.snap; this.render(); });
    const guides = button(canvas.smartGuides ? "Guides: on" : "Guides: off", () => { canvas.smartGuides = !canvas.smartGuides; this.render(); });
    const state = el("select", { "aria-label": "Button state preview" });
    for (const s of ["normal", "hover", "pressed"]) state.append(el("option", { value: s, text: `Buttons: ${s}` }));
    state.value = canvas.buttonState;
    state.addEventListener("change", () => { canvas.buttonState = state.value as "normal" | "hover" | "pressed"; canvas.render(); });
    const anim = button(this.animating ? "Animation: on" : "Animation: off", () => this.toggleAnimation());
    const theme = button("Theme", () => {
      const cur = document.documentElement.dataset["theme"];
      document.documentElement.dataset["theme"] = cur === "dark" ? "light" : "dark";
      this.render();
    }, "Toggle light/dark");
    t.append(group("View", sim, button("Fit", () => canvas.fit(), "Fit (double-click canvas)"), grid, snap, guides, state, anim, theme));
    if (this.env.api) {
      const players = el("select", { "aria-label": "Preview player" });
      players.append(el("option", { value: "", text: "Preview on…" }));
      players.addEventListener("focus", () => void this.loadPlayers(players));
      players.addEventListener("change", () => { this.previewPlayer = players.value; });
      t.append(group("Preview", players, button("Push preview", () => this.preview()), button("Stop", () => this.stopPreview())));
    }
  }

  private simPreset = "1280x720 auto";
  private setSim(name: string): void {
    this.simPreset = name;
    const p = PRESETS.find((x) => x.name === name) ?? PRESETS[0]!;
    const vp = viewportForWindow(p.w, p.h, p.scale);
    this.env.canvas.viewport = { width: vp.width, height: vp.height };
    this.env.canvas.fit();
    this.render();
  }

  private animating = false;
  private animTimer: number | null = null;
  private toggleAnimation(): void {
    this.animating = !this.animating;
    if (this.animTimer !== null) window.clearInterval(this.animTimer);
    this.animTimer = this.animating ? window.setInterval(() => { this.env.canvas.frameTick++; this.env.canvas.render(); }, 50) : null;
    this.render();
  }

  private renderLeft(): void {
    const { store } = this.env;
    const left = this.left;
    left.replaceChildren();
    left.append(el("h2", { text: "Documents" }));
    const list = el("div", { class: "doclist", role: "tablist" });
    for (const kind of ["screen", "hud"] as DocKind[]) {
      list.append(el("h3", { text: kind === "screen" ? "Screens" : "HUDs" }));
      for (const [key, st] of store.docs) {
        if (st.kind !== kind) continue;
        const b = el("button", { type: "button", role: "tab", class: key === store.current ? "tab active" : "tab", text: st.id + (st.dirty ? " *" : "") });
        const lock = store.locks[`${kind.toUpperCase()}:${st.id}`];
        if (lock) b.title = `locked by ${lock}`;
        b.addEventListener("click", () => { store.open(kind, st.id); this.env.canvas.fit(); });
        list.append(b);
      }
    }
    left.append(list);
    left.append(el("h2", { text: "Layers" }));
    const st = store.currentDoc();
    const layers = el("ul", { class: "layers", role: "listbox", "aria-label": "Layers", "aria-multiselectable": "true" });
    if (st) {
      const render = (elements: Element[], depth: number) => {
        for (const e of [...elements].reverse()) {
          const li = el("li", { role: "option", class: store.selection.includes(e.id) ? "selected" : "", "aria-selected": String(store.selection.includes(e.id)) });
          li.style.paddingLeft = `${8 + depth * 14}px`;
          const name = el("span", { class: "name", text: `${e.type}: ${e.id}` });
          name.addEventListener("click", (ev) => store.select(ev.shiftKey ? [...new Set([...store.selection, e.id])] : [e.id]));
          name.addEventListener("dblclick", () => this.rename(e.id));
          const hide = button(e.visible === false ? "👁‍🗨" : "👁", () => store.mutate((d) => { const t = findElement(d, e.id); if (t) { if (t.visible === false) delete t.visible; else t.visible = false; } }), "Hide/show");
          const lock = button(e.locked ? "🔒" : "🔓", () => store.mutate((d) => { const t = findElement(d, e.id); if (t) { if (t.locked) delete t.locked; else t.locked = true; } }), "Lock/unlock in editor");
          const up = button("▲", () => this.reorder(e.id, 1), "Bring forward");
          const down = button("▼", () => this.reorder(e.id, -1), "Send backward");
          li.append(name, hide, lock, up, down);
          layers.append(li);
          if (e.type === "group") render(e.children, depth + 1);
        }
      };
      render(st.doc.elements, 0);
    }
    left.append(layers);
    left.append(el("h2", { text: "Images" }));
    const images = el("div", { class: "images" });
    for (const [key, meta] of Object.entries(store.images)) {
      const row = el("div", { class: "image-row" });
      const img = el("img", { src: meta.dataUrl ?? this.env.imageUrl(key), alt: key, width: "32", height: "32" });
      const label = el("span", { class: "name", text: `${key} ${meta.width ?? "?"}x${meta.height ?? "?"}${meta.frames > 1 ? ` ×${meta.frames}` : ""}` });
      row.append(img, label, button("Use", () => this.add("image", key), "Add an element with this image"),
        button("Replace", () => void this.uploadImage(key), "Upload a new PNG under this key; placements keep working"),
        button("✕", () => void this.deleteImage(key), "Delete (warns when used)"));
      images.append(row);
    }
    images.append(button("Upload PNG…", () => void this.uploadImage(null)));
    left.append(images);
  }

  private renderRight(): void {
    const { store } = this.env;
    const right = this.right;
    right.replaceChildren();
    const st = store.currentDoc();
    if (!st) {
      right.append(el("p", { class: "muted", text: "Create or open a document." }));
      return;
    }
    const errors = validate(st.kind, st.doc);
    this.problems.replaceChildren();
    for (const e of errors) this.problems.append(el("div", { class: "problem", text: e }));
    if (store.selection.length === 0) {
      right.append(el("h2", { text: `${st.kind} ${st.id}` }));
      right.append(this.docForm(st.doc));
    } else if (store.selection.length === 1) {
      const element = findElement(st.doc, store.selection[0]!);
      if (element) {
        right.append(el("h2", { text: `${element.type}: ${element.id}` }));
        right.append(this.elementForm(element));
      }
    } else {
      right.append(el("h2", { text: `${store.selection.length} elements` }));
      right.append(el("p", { class: "muted", text: "Use the align buttons, arrow keys, duplicate or delete." }));
    }
    right.append(el("h3", { text: errors.length ? `Problems (${errors.length})` : "Valid" }), this.problems);
  }

  private field(label: string, input: HTMLElement): HTMLElement {
    const id = `f_${Math.random().toString(36).slice(2)}`;
    input.id = id;
    return el("label", { class: "field", for: id }, el("span", { text: label }), input);
  }

  private textInput(value: string, onChange: (v: string) => void, type = "text"): HTMLInputElement {
    const i = el("input", { type, value });
    i.addEventListener("change", () => onChange(i.value));
    return i;
  }

  private numberInput(value: number, onChange: (v: number) => void, step = 1): HTMLInputElement {
    const i = el("input", { type: "number", value: String(value), step: String(step) });
    i.addEventListener("change", () => { const v = Number(i.value); if (!Number.isNaN(v)) onChange(v); });
    return i;
  }

  private select(options: string[], value: string, onChange: (v: string) => void): HTMLSelectElement {
    const s = el("select");
    for (const o of options) s.append(el("option", { value: o, text: o }));
    s.value = value;
    s.addEventListener("change", () => onChange(s.value));
    return s;
  }

  private check(value: boolean, onChange: (v: boolean) => void): HTMLInputElement {
    const c = el("input", { type: "checkbox" });
    c.checked = value;
    c.addEventListener("change", () => onChange(c.checked));
    return c;
  }

  private mutateElement(id: string, fn: (e: Element) => void): void {
    this.env.store.mutate((doc) => { const e = findElement(doc, id); if (e) fn(e); });
  }

  private docForm(doc: Doc): HTMLElement {
    const f = el("div", { class: "form" });
    const { store } = this.env;
    f.append(this.field("Title", this.textInput((doc as { title?: string }).title ?? "", (v) => store.mutate((d) => { if (v) (d as { title?: string }).title = v; else delete (d as { title?: string }).title; }))));
    if (doc.type === "screen") {
      f.append(this.field("Carrier", this.select(["AUTO", "BOSSBAR", "TITLE"], doc.carrier ?? "AUTO", (v) => store.mutate((d) => { (d as typeof doc).carrier = v as "AUTO" | "BOSSBAR" | "TITLE"; }))));
      f.append(this.field("Background image", this.select(["(none)", ...Object.keys(store.images)], doc.background?.image ?? "(none)", (v) => store.mutate((d) => {
        const s = d as typeof doc; s.background ??= {}; if (v === "(none)") delete s.background.image; else s.background.image = v; if (!s.background.image && !s.background.color) delete s.background; }))));
      f.append(this.field("Background colour #AARRGGBB", this.textInput(doc.background?.color ?? "", (v) => store.mutate((d) => {
        const s = d as typeof doc; s.background ??= {}; if (v) s.background.color = v; else delete s.background.color; if (!s.background.image && !s.background.color && s.background.opaque === undefined) delete s.background; }))));
      f.append(this.field("Opaque (hide the world)", this.check(doc.background?.opaque ?? true, (v) => store.mutate((d) => { const s = d as typeof doc; s.background ??= {}; s.background.opaque = v; }))));
      f.append(this.field("Close key", this.select(["SWAP_HAND", "DROP", "NONE"], doc["close-key"] ?? "SWAP_HAND", (v) => store.mutate((d) => { (d as typeof doc)["close-key"] = v as "SWAP_HAND" | "DROP" | "NONE"; }))));
    } else {
      f.append(this.field("Carrier", this.select(["AUTO", "BOSSBAR", "ACTION_BAR", "TITLE", "SUBTITLE"], doc.carrier ?? "AUTO", (v) => store.mutate((d) => { (d as typeof doc).carrier = v as "AUTO" | "BOSSBAR" | "ACTION_BAR" | "TITLE" | "SUBTITLE"; }))));
      f.append(this.field("Priority", this.numberInput(doc.priority ?? 100, (v) => store.mutate((d) => { (d as typeof doc).priority = v; }))));
      f.append(this.field("Refresh ticks", this.numberInput(doc["refresh-ticks"] ?? 20, (v) => store.mutate((d) => { (d as typeof doc)["refresh-ticks"] = v; }))));
      f.append(this.field("Visible if", this.textInput(doc["visible-if"] ?? "", (v) => store.mutate((d) => { if (v) (d as typeof doc)["visible-if"] = v; else delete (d as typeof doc)["visible-if"]; }))));
    }
    f.append(this.field("Permission", this.textInput(doc.permission ?? "", (v) => store.mutate((d) => { if (v) d.permission = v; else delete d.permission; }))));
    const del = button("Delete document", () => void this.deleteDocument());
    del.className = "danger";
    f.append(del);
    return f;
  }

  private elementForm(e: Element): HTMLElement {
    const f = el("div", { class: "form" });
    const id = e.id;
    const { store } = this.env;
    f.append(this.field("Id", this.textInput(e.id, (v) => this.renameTo(id, v))));
    f.append(this.field("Anchor", this.select(ANCHORS, e.anchor ?? "CENTER", (v) => this.mutateElement(id, (t) => { t.anchor = v as Anchor; }))));
    f.append(this.field("X", this.numberInput(e.x ?? 0, (v) => this.mutateElement(id, (t) => { t.x = Math.round(v); }))));
    f.append(this.field("Y", this.numberInput(e.y ?? 0, (v) => this.mutateElement(id, (t) => { t.y = Math.round(v); }))));
    f.append(this.field("Z", this.numberInput(e.z ?? 0, (v) => this.mutateElement(id, (t) => { t.z = Math.round(v); }))));
    const imageSelect = (current: string | undefined, set: (t: Element, v: string | undefined) => void) =>
      this.select(["(none)", ...Object.keys(store.images)], current ?? "(none)", (v) => this.mutateElement(id, (t) => set(t, v === "(none)" ? undefined : v)));
    switch (e.type) {
      case "image":
        f.append(this.field("Image", imageSelect(e.image, (t, v) => { if (t.type === "image" && v) t.image = v; })));
        f.append(this.field("Scale", this.select(store.settings.scaleSteps.map(String), String(e.scale ?? 1), (v) => this.mutateElement(id, (t) => { if (t.type === "image") { t.scale = Number(v); delete t.width; delete t.height; } }))));
        f.append(this.field("Opacity (0.05–1)", this.numberInput(e.opacity ?? 1, (v) => this.mutateElement(id, (t) => { if (t.type === "image") t.opacity = Math.max(0.05, Math.min(1, v)); }), 0.05)));
        f.append(this.field("Tint #RRGGBB", this.textInput(e.tint ?? "", (v) => this.mutateElement(id, (t) => { if (t.type === "image") { if (v) t.tint = v; else delete t.tint; } }))));
        f.append(this.field("Animation ticks/frame (0 = off)", this.numberInput(e.animation?.["ticks-per-frame"] ?? 0, (v) => this.mutateElement(id, (t) => {
          if (t.type !== "image") return; if (v <= 0) delete t.animation; else t.animation = { "ticks-per-frame": Math.round(v), loop: t.animation?.loop ?? true }; }))));
        break;
      case "text":
        f.append(this.field("Text", this.textInput(e.text, (v) => this.mutateElement(id, (t) => { if (t.type === "text") t.text = v; }))));
        f.append(this.field("Colour #RRGGBB", this.textInput(e.color ?? "#FFFFFF", (v) => this.mutateElement(id, (t) => { if (t.type === "text") t.color = v; }))));
        f.append(this.field("Shadow", this.check(e.shadow ?? false, (v) => this.mutateElement(id, (t) => { if (t.type === "text") t.shadow = v; }))));
        f.append(this.field("Bold", this.check(e.bold ?? false, (v) => this.mutateElement(id, (t) => { if (t.type === "text") t.bold = v; }))));
        f.append(this.field("Align", this.select(["left", "center", "right"], e.align ?? "center", (v) => this.mutateElement(id, (t) => { if (t.type === "text") t.align = v as "left" | "center" | "right"; }))));
        break;
      case "button":
        f.append(this.field("Image", imageSelect(e.image, (t, v) => { if (t.type === "button") { if (v) t.image = v; else delete t.image; } })));
        f.append(this.field("Width", this.numberInput(e.width, (v) => this.mutateElement(id, (t) => { if (t.type === "button") t.width = Math.max(1, Math.round(v)); }))));
        f.append(this.field("Height", this.numberInput(e.height, (v) => this.mutateElement(id, (t) => { if (t.type === "button") t.height = Math.max(1, Math.round(v)); }))));
        f.append(this.field("Label", this.textInput(e.label?.text ?? "", (v) => this.mutateElement(id, (t) => { if (t.type === "button") { if (v) t.label = { ...(t.label ?? { text: "" }), text: v }; else delete t.label; } }))));
        f.append(this.field("Label colour", this.textInput(e.label?.color ?? "#FFFFFF", (v) => this.mutateElement(id, (t) => { if (t.type === "button" && t.label) t.label.color = v; }))));
        f.append(this.field("Hover image", imageSelect(e.states?.hover?.image, (t, v) => { if (t.type === "button") { t.states ??= {}; if (v) t.states.hover = { ...(t.states.hover ?? {}), image: v }; else delete t.states.hover; } })));
        f.append(this.field("Pressed image", imageSelect(e.states?.pressed?.image, (t, v) => { if (t.type === "button") { t.states ??= {}; if (v) t.states.pressed = { ...(t.states.pressed ?? {}), image: v }; else delete t.states.pressed; } })));
        f.append(this.field("Permission", this.textInput(e.permission ?? "", (v) => this.mutateElement(id, (t) => { if (t.type === "button") { if (v) t.permission = v; else delete t.permission; } }))));
        f.append(this.field("Enabled if", this.textInput(e["enabled-if"] ?? "", (v) => this.mutateElement(id, (t) => { if (t.type === "button") { if (v) t["enabled-if"] = v; else delete t["enabled-if"]; } }))));
        f.append(this.field("Click actions (JSON array)", this.textInput(JSON.stringify(e.actions?.click ?? []), (v) => {
          try {
            const parsed = JSON.parse(v) as unknown;
            if (!Array.isArray(parsed)) throw new Error("not an array");
            this.mutateElement(id, (t) => { if (t.type === "button") { t.actions ??= {}; if (parsed.length) t.actions.click = parsed as Action[]; else delete t.actions.click; } });
          } catch (err) { this.flash(`actions: ${(err as Error).message}`); }
        })));
        break;
      case "slot":
        f.append(this.field("Slot (0–53)", this.numberInput(e.slot, (v) => this.mutateElement(id, (t) => { if (t.type === "slot") t.slot = Math.max(0, Math.min(53, Math.round(v))); }))));
        break;
      case "group":
        f.append(el("p", { class: "muted", text: `${e.children.length} children` }));
        break;
    }
    f.append(this.field("Visible if", this.textInput(e["visible-if"] ?? "", (v) => this.mutateElement(id, (t) => { if (v) t["visible-if"] = v; else delete t["visible-if"]; }))));
    f.append(this.field("Locked in editor", this.check(e.locked ?? false, (v) => this.mutateElement(id, (t) => { if (v) t.locked = true; else delete t.locked; }))));
    const p = this.env.canvas.placedOf(e.id);
    if (p) f.append(el("p", { class: "muted", text: `Placed at ${p.x},${p.y} ${p.width}x${p.height}` + (p.exactX && p.exactY ? " (exact on every client)" : " (edge anchored: depends on the player's calibration)") }));
    return f;
  }

  private renderStatus(): void {
    const { store } = this.env;
    const st = store.currentDoc();
    const parts: string[] = [];
    parts.push(store.standalone ? "Standalone mode: changes stay in this browser; export builds the pack locally" : `Connected${this.syncState ? ` (${this.syncState})` : ""}`);
    if (st) parts.push(`${st.kind} ${st.id} rev ${st.revision}${st.dirty ? " (unsaved)" : ""}`);
    parts.push(`viewport ${this.env.canvas.viewport.width}x${this.env.canvas.viewport.height} zoom ${this.env.canvas.zoom.toFixed(1)}`);
    if (this.previewState) parts.push(`preview: ${this.previewState}`);
    if (this.message) parts.push(this.message);
    this.status.textContent = parts.join(" · ");
  }

  private message = "";
  flash(text: string): void {
    this.message = text;
    this.renderStatus();
    window.setTimeout(() => { if (this.message === text) { this.message = ""; this.renderStatus(); } }, 4000);
  }

  // --- actions ------------------------------------------------------------------------------------------------------------
  private newDocument(kind: DocKind, template?: Doc): void {
    const id = window.prompt("Document id (lower-case letters, digits, underscores)", `${kind}_${this.env.store.docs.size + 1}`);
    if (!id) return;
    if (!/^[a-z][a-z0-9_]{0,63}$/.test(id)) { this.flash("bad id"); return; }
    const doc: Doc = template ? { ...clone(template), id } as Doc : kind === "screen"
      ? { schema: 1, type: "screen", id, background: { color: "#CC101820", opaque: true }, elements: [] }
      : { schema: 1, type: "hud", id, carrier: "BOSSBAR", elements: [] };
    const { store } = this.env;
    store.put(kind, id, doc, 0);
    const st = store.docs.get(`${kind}:${id}`)!;
    st.dirty = true;
    st.saved = { ...clone(doc), elements: [] } as Doc;
    store.open(kind, id);
    store.autosaveLocal();
    this.env.canvas.fit();
  }

  private templates(): void {
    const choice = window.prompt("Template number:\n" + TEMPLATES.map((t, i) => `${i + 1}. ${t.name}: ${t.description}`).join("\n"), "1");
    const idx = Number(choice) - 1;
    const t = TEMPLATES[idx];
    if (!t) return;
    const doc = t.build("template");
    this.newDocument(doc.type, doc);
  }

  private add(type: "image" | "text" | "button", imageKey?: string): void {
    const { store, canvas } = this.env;
    const st = store.currentDoc();
    if (!st) { this.flash("open a document first"); return; }
    const id = freeId(st.doc, type);
    const cx = Math.round(canvas.viewport.width / 2), cy = Math.round(canvas.viewport.height / 2);
    const firstImage = imageKey ?? Object.keys(store.images)[0] ?? "image";
    store.mutate((doc) => {
      const base = { id, anchor: "TOP_LEFT" as const, x: cx - 16, y: cy - 8 };
      const element: Element = type === "image" ? { ...base, type: "image", image: firstImage }
        : type === "text" ? { ...base, type: "text", text: "Text", shadow: false }
        : { ...base, type: "button", width: 96, height: 20, x: cx - 48, y: cy - 10, label: { text: "Button", color: "#101418" } };
      doc.elements.push(element);
    });
    store.select([id]);
  }

  private duplicate(): void {
    const { store } = this.env;
    const st = store.currentDoc();
    if (!st || store.selection.length === 0) return;
    const newIds: string[] = [];
    store.mutate((doc) => {
      for (const id of store.selection) {
        const src = findElement(doc, id);
        const arr = containerOf(doc, id);
        if (!src || !arr) continue;
        const copy = clone(src);
        copy.id = freeId(doc, id);
        copy.x = (copy.x ?? 0) + store.settings.grid;
        copy.y = (copy.y ?? 0) + store.settings.grid;
        arr.push(copy);
        newIds.push(copy.id);
      }
    });
    store.select(newIds);
  }

  private remove(): void {
    const { store } = this.env;
    if (store.selection.length === 0) return;
    const ids = [...store.selection];
    store.mutate((doc) => { for (const id of ids) Canvas.remove(doc, id); });
    store.select([]);
  }

  private reorder(id: string, direction: number): void {
    this.env.store.mutate((doc) => {
      const arr = containerOf(doc, id);
      if (!arr) return;
      const i = arr.findIndex((e) => e.id === id);
      const j = i + direction;
      if (i < 0 || j < 0 || j >= arr.length) return;
      [arr[i], arr[j]] = [arr[j]!, arr[i]!];
    });
  }

  private rename(id: string): void {
    const v = window.prompt("New id", id);
    if (v) this.renameTo(id, v);
  }

  private renameTo(id: string, v: string): void {
    if (!/^[a-z][a-z0-9_]{0,63}$/.test(v)) { this.flash("ids are lower-case letters, digits and underscores"); return; }
    const st = this.env.store.currentDoc();
    if (!st || (v !== id && flatten(st.doc.elements).some((e) => e.id === v))) { this.flash("id already exists"); return; }
    this.env.store.mutate((doc) => { const e = findElement(doc, id); if (e) e.id = v; });
    this.env.store.select([v]);
  }

  private copy(): void {
    const st = this.env.store.currentDoc();
    if (!st) return;
    this.clipboard = this.env.store.selection.map((id) => findElement(st.doc, id)).filter((e): e is Element => !!e).map(clone);
  }

  private paste(): void {
    if (this.clipboard.length === 0) return;
    const ids: string[] = [];
    this.env.store.mutate((doc) => {
      for (const src of this.clipboard) {
        const copy = clone(src);
        copy.id = freeId(doc, copy.id);
        copy.x = (copy.x ?? 0) + 4;
        copy.y = (copy.y ?? 0) + 4;
        doc.elements.push(copy);
        ids.push(copy.id);
      }
    });
    this.env.store.select(ids);
  }

  private async save(): Promise<void> {
    const { store, api } = this.env;
    const st = store.currentDoc();
    if (!st) return;
    const errors = validate(st.kind, st.doc);
    if (errors.length) { this.flash(`not saved: ${errors[0]}`); return; }
    if (!api) { st.saved = clone(st.doc); st.dirty = false; store.autosaveLocal(); store.emit(); this.flash("saved in this browser"); return; }
    try {
      const r = await api.save(st.kind, st.id, st.doc);
      store.markSaved(r.revision);
      this.env.sync?.revisions.set(`${st.kind}:${st.id}`, r.revision);
      this.flash("saved");
    } catch (e) {
      this.flash(`save failed: ${(e as Error).message}`);
    }
  }

  private async deleteDocument(): Promise<void> {
    const { store, api } = this.env;
    const st = store.currentDoc();
    if (!st || !window.confirm(`Delete ${st.kind} ${st.id}? Backups are kept on the server.`)) return;
    try {
      if (api) await api.remove(st.kind, st.id);
      store.removeDoc(st.kind, st.id);
      store.autosaveLocal();
    } catch (e) {
      this.flash(`delete failed: ${(e as Error).message}`);
    }
  }

  private async uploadImage(replaceKey: string | null): Promise<void> {
    const input = el("input", { type: "file", accept: "image/png" });
    input.addEventListener("change", async () => {
      const file = input.files?.[0];
      if (!file) return;
      const key = replaceKey ?? window.prompt("Image key", file.name.replace(/\.png$/i, "").toLowerCase().replace(/[^a-z0-9_]/g, "_").replace(/^[^a-z]+/, "img_"));
      if (!key || !/^[a-z][a-z0-9_]{0,63}$/.test(key)) { this.flash("bad image key"); return; }
      const framesText = window.prompt("Frames (1 for a plain image; N for a vertical strip of N frames)", String(this.env.store.images[key]?.frames ?? 1)) ?? "1";
      const frames = Math.max(1, Math.min(256, Number(framesText) || 1));
      const bytes = new Uint8Array(await file.arrayBuffer());
      if (bytes.length < 8 || bytes[0] !== 0x89 || bytes[1] !== 0x50) { this.flash("not a PNG"); return; }
      const b64 = btoa(String.fromCharCode(...bytes));
      if (this.env.api) {
        try {
          await this.env.api.uploadImage(key, b64, frames > 1 ? { count: frames, direction: "vertical" } : undefined);
          this.flash(`uploaded ${key}`);
        } catch (e) { this.flash(`upload failed: ${(e as Error).message}`); }
      } else {
        const dataUrl = `data:image/png;base64,${b64}`;
        const img = new Image();
        img.src = dataUrl;
        await img.decode();
        this.env.store.images[key] = { file: `images/${key}.png`, width: img.naturalWidth, height: img.naturalHeight,
          frameWidth: img.naturalWidth, frameHeight: Math.floor(img.naturalHeight / frames), frames, direction: "vertical", dataUrl };
        this.env.imageCache.delete(key);
        this.env.store.autosaveLocal();
        this.env.store.emit();
      }
    });
    input.click();
  }

  private async deleteImage(key: string): Promise<void> {
    const users: string[] = [];
    for (const st of this.env.store.docs.values()) {
      if (flatten(st.doc.elements).some((e) => (e.type === "image" && e.image === key) || (e.type === "button" && (e.image === key || e.states?.hover?.image === key || e.states?.pressed?.image === key)))
        || (st.doc.type === "screen" && st.doc.background?.image === key)) users.push(`${st.kind}:${st.id}`);
    }
    if (users.length && !window.confirm(`${key} is used by ${users.join(", ")}. Delete anyway?`)) return;
    try {
      if (this.env.api) await this.env.api.deleteImage(key, users.length > 0);
      delete this.env.store.images[key];
      this.env.imageCache.delete(key);
      this.env.store.autosaveLocal();
      this.env.store.emit();
    } catch (e) { this.flash(`delete failed: ${(e as Error).message}`); }
  }

  private async loadPlayers(select: HTMLSelectElement): Promise<void> {
    if (!this.env.api) return;
    try {
      const players = await this.env.api.players();
      const current = select.value;
      select.replaceChildren(el("option", { value: "", text: "Preview on…" }));
      for (const p of players) select.append(el("option", { value: p.name, text: `${p.name} (${p.pack})` }));
      select.value = current;
    } catch { /* keep the list */ }
  }

  private preview(): void {
    const st = this.env.store.currentDoc();
    if (!st || !this.previewPlayer) { this.flash("pick a player first"); return; }
    const errors = validate(st.kind, st.doc);
    if (errors.length) { this.flash(`cannot preview: ${errors[0]}`); return; }
    if (!this.env.sync?.send({ type: "preview", player: this.previewPlayer, kind: st.kind, document: st.doc })) this.flash("not connected");
    this.previewState = "pushing";
    this.renderStatus();
  }

  private stopPreview(): void {
    this.env.sync?.send({ type: "preview-stop" });
    this.previewState = "";
    this.renderStatus();
  }

  private async export(): Promise<void> {
    this.flash("building export…");
    try {
      const result = await exportProject(this.env.store, this.env.imageUrl, this.env.api ? async () => {
        const r = await fetch("api/pack.zip", { credentials: "same-origin" });
        return r.ok ? new Uint8Array(await r.arrayBuffer()) : null;
      } : null);
      download(result.blob, "uiforge-project.zip");
      this.flash(`exported (pack: ${result.path === "server-pack" ? "built by the server" : "built in the browser"})` + (result.warnings.length ? `, ${result.warnings.length} warnings in console` : ""));
      for (const w of result.warnings) console.warn("export:", w);
    } catch (e) { this.flash(`export failed: ${(e as Error).message}`); }
  }

  // --- sync ------------------------------------------------------------------------------------------------------------------
  private onSync(m: WsMessage): void {
    const { store } = this.env;
    switch (m.type) {
      case "changed": {
        const kind = m["kind"] as DocKind, id = m["id"] as string;
        const result = store.remoteChanged(kind, id, m["document"] as Doc, m["revision"] as number);
        if (result === "kept") this.flash(`${kind} ${id} changed on the server; your unsaved edits are kept (save overwrites)`);
        break;
      }
      case "removed": store.removeDoc(m["kind"] as DocKind, m["id"] as string); break;
      case "conflict": this.flash(`conflict: ${m["message"] as string}`); break;
      case "selection-denied": this.flash(`element ${m["element"] as string} is selected by ${m["by"] as string}`); break;
      case "locks": store.locks = (m["locks"] as Record<string, string>) ?? {}; store.emit(); break;
      case "lock-denied": this.flash(`locked by ${m["by"] as string}`); break;
      case "images": void this.reloadProject(); break;
      case "preview-status": this.previewState = `${m["state"] as string} (${m["message"] as string})`; this.renderStatus(); break;
      case "error": this.flash(`server: ${m["message"] as string}`); break;
      case "welcome": {
        const project = m["project"] as { locks?: Record<string, string> } | undefined;
        if (project?.locks) store.locks = project.locks;
        store.emit();
        break;
      }
      default: break;
    }
  }

  private async reloadProject(): Promise<void> {
    if (!this.env.api) return;
    try {
      const p = await this.env.api.project();
      this.env.store.images = p.images;
      this.env.imageCache.clear();
      this.env.store.emit();
    } catch { /* next change will retry */ }
  }

  // --- keyboard ------------------------------------------------------------------------------------------------------------------
  private onKey(e: KeyboardEvent): void {
    const target = e.target as HTMLElement | null;
    if (target && (target.tagName === "INPUT" || target.tagName === "SELECT" || target.tagName === "TEXTAREA")) return;
    const mod = e.ctrlKey || e.metaKey;
    const { store, canvas } = this.env;
    if (mod && e.key.toLowerCase() === "z") { e.preventDefault(); if (e.shiftKey) store.redo(); else store.undo(); return; }
    if (mod && e.key.toLowerCase() === "y") { e.preventDefault(); store.redo(); return; }
    if (mod && e.key.toLowerCase() === "s") { e.preventDefault(); void this.save(); return; }
    if (mod && e.key.toLowerCase() === "d") { e.preventDefault(); this.duplicate(); return; }
    if (mod && e.key.toLowerCase() === "c") { this.copy(); return; }
    if (mod && e.key.toLowerCase() === "v") { this.paste(); return; }
    if (mod && e.key.toLowerCase() === "a") { e.preventDefault(); const st = store.currentDoc(); if (st) store.select(flatten(st.doc.elements).map((x) => x.id)); return; }
    if (e.key === "Delete" || e.key === "Backspace") { this.remove(); return; }
    if (e.key === "Escape") { store.select([]); return; }
    const step = e.shiftKey ? store.settings.grid : 1;
    if (e.key === "ArrowLeft") { e.preventDefault(); canvas.nudge(-step, 0); }
    if (e.key === "ArrowRight") { e.preventDefault(); canvas.nudge(step, 0); }
    if (e.key === "ArrowUp") { e.preventDefault(); canvas.nudge(0, -step); }
    if (e.key === "ArrowDown") { e.preventDefault(); canvas.nudge(0, step); }
    if (e.key === "g") { canvas.showGrid = !canvas.showGrid; this.render(); }
  }
}
