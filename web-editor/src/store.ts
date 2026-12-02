// Application state: documents, images, selection, undo/redo, dirty tracking, local autosave.
import { clone, type Doc, type DocKind, type Element, type ImageMeta } from "./model";

export interface DocState { kind: DocKind; id: string; doc: Doc; saved: Doc; revision: number; undo: Doc[]; redo: Doc[]; dirty: boolean }

export type Listener = () => void;

const LOCAL_KEY = "uiforge.editor.autosave";

export class Store {
  readonly docs = new Map<string, DocState>();
  images: Record<string, ImageMeta> = {};
  lang: Record<string, Record<string, string>> = {};
  settings = { scaleSteps: [0.25, 0.5, 0.75, 1, 1.5, 2, 3, 4], maxGlyphHeight: 255, guiWidth: 427, guiHeight: 240, grid: 8, locale: "en" };
  locks: Record<string, string> = {};
  current: string | null = null;
  selection: string[] = [];
  standalone = false;
  readonly: string | null = null;
  private readonly listeners = new Set<Listener>();

  static key(kind: DocKind, id: string): string {
    return `${kind}:${id}`;
  }

  subscribe(l: Listener): () => void {
    this.listeners.add(l);
    return () => this.listeners.delete(l);
  }

  emit(): void {
    for (const l of this.listeners) l();
  }

  currentDoc(): DocState | undefined {
    return this.current ? this.docs.get(this.current) : undefined;
  }

  put(kind: DocKind, id: string, doc: Doc, revision: number): void {
    this.docs.set(Store.key(kind, id), { kind, id, doc: clone(doc), saved: clone(doc), revision, undo: [], redo: [], dirty: false });
  }

  /** Server-side change: adopt it unless we have unsaved edits (then keep ours and remember the revision). */
  remoteChanged(kind: DocKind, id: string, doc: Doc, revision: number): "adopted" | "kept" {
    const key = Store.key(kind, id);
    const existing = this.docs.get(key);
    if (!existing || !existing.dirty) {
      this.put(kind, id, doc, revision);
      this.emit();
      return "adopted";
    }
    existing.saved = clone(doc);
    existing.revision = revision;
    this.emit();
    return "kept";
  }

  removeDoc(kind: DocKind, id: string): void {
    const key = Store.key(kind, id);
    this.docs.delete(key);
    if (this.current === key) {
      this.current = this.docs.keys().next().value ?? null;
      this.selection = [];
    }
    this.emit();
  }

  open(kind: DocKind, id: string): void {
    this.current = Store.key(kind, id);
    this.selection = [];
    this.emit();
  }

  /** Applies a mutation to the current document with an undo snapshot. */
  mutate(fn: (doc: Doc) => void): void {
    const st = this.currentDoc();
    if (!st) return;
    const before = clone(st.doc);
    fn(st.doc);
    if (JSON.stringify(before) === JSON.stringify(st.doc)) return;
    st.undo.push(before);
    if (st.undo.length > 100) st.undo.shift();
    st.redo = [];
    st.dirty = JSON.stringify(st.doc) !== JSON.stringify(st.saved);
    this.autosaveLocal();
    this.emit();
  }

  undo(): void {
    const st = this.currentDoc();
    const prev = st?.undo.pop();
    if (!st || !prev) return;
    st.redo.push(clone(st.doc));
    st.doc = prev;
    st.dirty = JSON.stringify(st.doc) !== JSON.stringify(st.saved);
    this.selection = this.selection.filter((id) => this.hasElement(id));
    this.autosaveLocal();
    this.emit();
  }

  redo(): void {
    const st = this.currentDoc();
    const next = st?.redo.pop();
    if (!st || !next) return;
    st.undo.push(clone(st.doc));
    st.doc = next;
    st.dirty = JSON.stringify(st.doc) !== JSON.stringify(st.saved);
    this.autosaveLocal();
    this.emit();
  }

  markSaved(revision: number): void {
    const st = this.currentDoc();
    if (!st) return;
    st.saved = clone(st.doc);
    st.revision = revision;
    st.dirty = false;
    this.autosaveLocal();
    this.emit();
  }

  hasElement(id: string): boolean {
    const st = this.currentDoc();
    return !!st && flattenIds(st.doc.elements).includes(id);
  }

  select(ids: string[]): void {
    this.selection = ids.filter((id) => this.hasElement(id));
    this.emit();
  }

  /** Dirty documents kept in localStorage so a closed tab does not lose work. */
  autosaveLocal(): void {
    try {
      const dirty: Record<string, { kind: DocKind; id: string; doc: Doc; revision: number }> = {};
      for (const [k, st] of this.docs) if (st.dirty) dirty[k] = { kind: st.kind, id: st.id, doc: st.doc, revision: st.revision };
      localStorage.setItem(LOCAL_KEY, JSON.stringify({ at: Date.now(), dirty, standalone: this.standalone,
        images: this.standalone ? this.images : undefined, all: this.standalone ? [...this.docs.values()].map((s) => ({ kind: s.kind, id: s.id, doc: s.doc })) : undefined }));
    } catch {
      // storage may be unavailable (private mode); the server copy still exists
    }
  }

  restoreLocal(): { kind: DocKind; id: string; doc: Doc; revision: number }[] {
    try {
      const raw = localStorage.getItem(LOCAL_KEY);
      if (!raw) return [];
      const parsed = JSON.parse(raw) as { dirty?: Record<string, { kind: DocKind; id: string; doc: Doc; revision: number }>;
        images?: Record<string, ImageMeta>; all?: { kind: DocKind; id: string; doc: Doc }[] };
      if (this.standalone) {
        if (parsed.images) this.images = parsed.images;
        for (const d of parsed.all ?? []) this.put(d.kind, d.id, d.doc, 1);
      }
      return Object.values(parsed.dirty ?? {});
    } catch {
      return [];
    }
  }
}

export function flattenIds(elements: Element[]): string[] {
  const out: string[] = [];
  for (const e of elements) {
    out.push(e.id);
    if (e.type === "group") out.push(...flattenIds(e.children));
  }
  return out;
}
