// REST + WebSocket clients. In standalone mode (no server reachable) nothing here is used.
import type { Doc, DocKind, ImageMeta } from "./model";

export interface Session { player: string; uuid: string; scopes: string[]; csrf: string; schema: number; protocol: number; plugin: string }

export interface ProjectSnapshot {
  screens: Record<string, { revision: number; document: Doc }>;
  huds: Record<string, { revision: number; document: Doc }>;
  images: Record<string, ImageMeta>;
  lang: Record<string, Record<string, string>>;
  settings: { "scale-steps": number[]; "max-glyph-height": number; "default-gui-width": number; "default-gui-height": number; grid: number; locale: string };
  problems: string[];
  locks: Record<string, string>;
}

export class ApiError extends Error {
  constructor(public readonly status: number, public readonly code: string, message: string, public readonly body?: unknown) {
    super(message);
  }
}

export class Api {
  constructor(private readonly csrf: string) {}

  static async session(): Promise<Session | null> {
    const r = await fetch("api/session", { credentials: "same-origin" });
    if (r.status === 401) return null;
    if (!r.ok) throw new ApiError(r.status, "session", `session request failed (${r.status})`);
    return (await r.json()) as Session;
  }

  private async call<T>(method: string, path: string, body?: unknown): Promise<T> {
    const r = await fetch(path, {
      method,
      credentials: "same-origin",
      headers: { "Content-Type": "application/json", "X-UIForge-CSRF": this.csrf },
      body: body === undefined ? null : JSON.stringify(body),
    });
    if (r.status === 204) return undefined as T;
    const text = await r.text();
    let json: unknown = null;
    try {
      json = text ? JSON.parse(text) : null;
    } catch {
      json = null;
    }
    if (!r.ok) {
      const err = json as { error?: string; message?: string } | null;
      throw new ApiError(r.status, err?.error ?? "http", err?.message ?? `${method} ${path} failed (${r.status})`, json);
    }
    return json as T;
  }

  project(): Promise<ProjectSnapshot> { return this.call("GET", "api/project"); }
  players(): Promise<{ name: string; uuid: string; pack: string }[]> { return this.call("GET", "api/players"); }
  save(kind: DocKind, id: string, doc: Doc): Promise<{ revision: number }> { return this.call("PUT", `api/${kind}s/${id}`, doc); }
  remove(kind: DocKind, id: string): Promise<void> { return this.call("DELETE", `api/${kind}s/${id}`); }
  uploadImage(key: string, pngBase64: string, frames?: { count: number; direction: string }): Promise<{ key: string }> {
    return this.call("POST", "api/images", { key, png: pngBase64, frames });
  }
  deleteImage(key: string, force: boolean): Promise<void> { return this.call("DELETE", `api/images/${key}${force ? "?force=true" : ""}`); }
  preview(player: string, kind: DocKind, document: Doc): Promise<{ status: string }> { return this.call("POST", "api/preview", { player, kind, document }); }
  stopPreview(player: string): Promise<void> { return this.call("DELETE", `api/preview?player=${encodeURIComponent(player)}`); }
  logout(): Promise<void> { return this.call("POST", "logout"); }
  imageUrl(key: string): string { return `api/images/${key}.png`; }
}

export type WsMessage = Record<string, unknown> & { type: string };

/** WebSocket client with reconnect, resync (`since`) and ping. */
export class Sync {
  private socket: WebSocket | null = null;
  private attempts = 0;
  private closed = false;
  private pingTimer: number | null = null;
  readonly revisions = new Map<string, number>();
  onMessage: (m: WsMessage) => void = () => {};
  onStatus: (s: "connecting" | "open" | "closed") => void = () => {};

  connect(): void {
    this.closed = false;
    this.open();
  }

  private open(): void {
    this.onStatus("connecting");
    const url = new URL("ws", window.location.href);
    url.protocol = url.protocol === "https:" ? "wss:" : "ws:";
    const ws = new WebSocket(url.toString());
    this.socket = ws;
    ws.onopen = () => {
      this.attempts = 0;
      this.onStatus("open");
      const since: Record<string, number> = {};
      for (const [k, v] of this.revisions) since[k] = v;
      this.send({ type: "hello", protocol: 1, since });
      if (this.pingTimer !== null) window.clearInterval(this.pingTimer);
      this.pingTimer = window.setInterval(() => this.send({ type: "ping", t: Date.now() }), 20_000);
    };
    ws.onmessage = (ev) => {
      try {
        const m = JSON.parse(String(ev.data)) as WsMessage;
        if (m.type === "changed" && typeof m.kind === "string" && typeof m.id === "string" && typeof m.revision === "number") {
          this.revisions.set(`${m.kind}:${m.id}`, m.revision);
        }
        this.onMessage(m);
      } catch {
        // ignore malformed frames
      }
    };
    ws.onclose = () => {
      this.onStatus("closed");
      if (this.pingTimer !== null) window.clearInterval(this.pingTimer);
      this.pingTimer = null;
      if (!this.closed) {
        const delay = Math.min(30_000, 1000 * 2 ** Math.min(this.attempts++, 5));
        window.setTimeout(() => this.open(), delay);
      }
    };
    ws.onerror = () => ws.close();
  }

  send(m: WsMessage): boolean {
    if (this.socket && this.socket.readyState === WebSocket.OPEN) {
      this.socket.send(JSON.stringify(m));
      return true;
    }
    return false;
  }

  close(): void {
    this.closed = true;
    this.socket?.close();
  }
}
