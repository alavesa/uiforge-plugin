import type { Doc } from "./model";

export interface Template { name: string; description: string; build: (id: string) => Doc }

export const TEMPLATES: Template[] = [
  {
    name: "Blank screen",
    description: "An empty screen with an opaque dark background.",
    build: (id) => ({ schema: 1, type: "screen", id, background: { color: "#CC101820", opaque: true }, elements: [] }),
  },
  {
    name: "Main menu",
    description: "Title, three centred buttons, footer.",
    build: (id) => ({
      schema: 1, type: "screen", id, title: "Menu", background: { color: "#E0101820", opaque: true },
      elements: [
        { id: "title", type: "text", anchor: "CENTER", y: -40, text: "Menu", color: "#FFD166", shadow: false },
        { id: "play", type: "button", anchor: "CENTER", y: -12, width: 96, height: 20, label: { text: "Play", color: "#101418" }, actions: { click: [{ type: "close" }] } },
        { id: "settings", type: "button", anchor: "CENTER", y: 12, width: 96, height: 20, label: { text: "Settings", color: "#101418" } },
        { id: "quit", type: "button", anchor: "CENTER", y: 36, width: 96, height: 20, label: { text: "Close", color: "#101418" }, actions: { click: [{ type: "close" }] } },
        { id: "footer", type: "text", anchor: "BOTTOM_CENTER", y: -8, text: "footer", color: "#6B7380", shadow: false },
      ],
    }),
  },
  {
    name: "Confirm dialog",
    description: "A question with Yes / No buttons.",
    build: (id) => ({
      schema: 1, type: "screen", id, background: { color: "#B0000000", opaque: true },
      elements: [
        { id: "question", type: "text", anchor: "CENTER", y: -16, text: "Are you sure?", shadow: false },
        { id: "yes", type: "button", anchor: "CENTER", x: -52, y: 8, width: 96, height: 20, label: { text: "Yes", color: "#101418" }, actions: { click: [{ type: "close" }] } },
        { id: "no", type: "button", anchor: "CENTER", x: 52, y: 8, width: 96, height: 20, label: { text: "No", color: "#101418" }, actions: { click: [{ type: "close" }] } },
      ],
    }),
  },
  {
    name: "Status HUD",
    description: "Boss-bar HUD with two placeholders.",
    build: (id) => ({
      schema: 1, type: "hud", id, carrier: "BOSSBAR", priority: 100, "refresh-ticks": 10,
      elements: [
        { id: "health", type: "text", anchor: "TOP_CENTER", x: -40, y: 4, text: "{var:health} / {var:max_health}", color: "#FF6B6B", shadow: true },
        { id: "clock", type: "text", anchor: "TOP_CENTER", x: 40, y: 4, text: "{var:clock}", color: "#FFD166", shadow: true },
      ],
    }),
  },
];
