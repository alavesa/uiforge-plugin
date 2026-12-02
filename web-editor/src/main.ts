// Entry point. Connected mode when the plugin's API answers; standalone mode otherwise (file://, vite dev without
// the plugin, or no session). Both modes share the same editor; the status bar always says which one is active.
import { Api, Sync } from "./api";
import { Canvas } from "./canvas";
import { Store } from "./store";
import { Ui } from "./ui";
import type { ImageMeta } from "./model";
import { SCHEMA_VERSION } from "./validate";

export { SCHEMA_VERSION };

async function boot(): Promise<void> {
  const root = document.getElementById("app");
  if (!root) return;
  const store = new Store();
  const imageCache = new Map<string, HTMLImageElement>();
  let api: Api | null = null;
  let sync: Sync | null = null;
  try {
    const session = await Api.session();
    if (session) {
      api = new Api(session.csrf);
      const project = await api.project();
      store.images = project.images;
      store.lang = project.lang;
      store.locks = project.locks;
      store.settings = { scaleSteps: project.settings["scale-steps"], maxGlyphHeight: project.settings["max-glyph-height"],
        guiWidth: project.settings["default-gui-width"], guiHeight: project.settings["default-gui-height"], grid: project.settings.grid, locale: project.settings.locale };
      for (const [id, e] of Object.entries(project.screens)) store.put("screen", id, e.document, e.revision);
      for (const [id, e] of Object.entries(project.huds)) store.put("hud", id, e.document, e.revision);
      sync = new Sync();
      for (const [k, st] of store.docs) sync.revisions.set(k, st.revision);
      if (session.schema !== SCHEMA_VERSION) console.warn(`schema mismatch: server ${session.schema}, editor ${SCHEMA_VERSION}`);
    } else if (location.pathname.startsWith("/") && location.protocol.startsWith("http") && (await fetch("api/schema", { credentials: "same-origin" })).status === 401) {
      root.replaceChildren(loginNeeded());
      return;
    }
  } catch {
    api = null;
  }
  if (!api) store.standalone = true;
  // Recover dirty documents kept in this browser (both modes).
  for (const d of store.restoreLocal()) {
    const existing = store.docs.get(`${d.kind}:${d.id}`);
    if (!existing || existing.revision === d.revision) {
      store.put(d.kind, d.id, d.doc, d.revision);
      const st = store.docs.get(`${d.kind}:${d.id}`)!;
      st.dirty = true;
      if (existing) st.saved = existing.saved;
    }
  }
  const imageUrl = (key: string): string => {
    const meta: ImageMeta | undefined = store.images[key];
    return meta?.dataUrl ?? (api ? api.imageUrl(key) : "");
  };
  const canvas = new Canvas(store, {
    image: (key) => {
      let img = imageCache.get(key);
      if (!img) {
        const url = imageUrl(key);
        if (!url) return undefined;
        img = new Image();
        img.onload = () => canvas.render();
        img.src = url;
        imageCache.set(key, img);
      }
      return img.complete && img.naturalWidth > 0 ? img : undefined;
    },
    size: (key) => {
      const meta = store.images[key];
      return meta?.frameWidth && meta.frameHeight ? { width: meta.frameWidth, height: meta.frameHeight } : undefined;
    },
  });
  canvas.viewport = { width: store.settings.guiWidth, height: store.settings.guiHeight };
  const ui = new Ui({ store, canvas, api, sync, imageUrl, imageCache });
  root.replaceChildren(ui.root);
  if (store.current === null) store.current = store.docs.keys().next().value ?? null;
  store.emit();
  requestAnimationFrame(() => canvas.fit());
  sync?.connect();
  window.addEventListener("beforeunload", (e) => {
    if ([...store.docs.values()].some((s) => s.dirty)) {
      e.preventDefault();
      e.returnValue = "";
    }
  });
}

function loginNeeded(): HTMLElement {
  const section = document.createElement("section");
  section.className = "shell";
  const h = document.createElement("h1");
  h.textContent = "UIForge Editor";
  const p = document.createElement("p");
  p.textContent = "No session. In the game, run /uiforge web and open the link it prints (single use, expires).";
  section.append(h, p);
  return section;
}

void boot();
