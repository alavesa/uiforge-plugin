# Web editor

Vite + vanilla TypeScript (ADR 0008), no CDN, bundled into the plugin jar under `web/`. Served at the web server's
root; log in through the link `/uiforge web` prints.

## Modes

- **Connected**: the editor loaded `GET /api/session`. Documents, images and settings come from the server;
  saves go through `PUT /api/<kind>s/<id>`; the WebSocket keeps every open editor and the in-game editor in sync
  (docs/PROTOCOL.md). The status bar shows the connection state.
- **Standalone**: no server answered (opened from `vite preview`, a static host, or `file://`). The project lives in
  this browser (localStorage), images are kept as data URLs, and "Download project" runs the pack builder in the
  browser. The status bar says so explicitly. The exported README states which path built the pack.

## Canvas

- Pan: middle button, Alt+drag or scroll; zoom: Ctrl/Cmd + wheel around the pointer; double-click or **Fit** to fit.
- Select: click; Shift+click adds; marquee on empty space (fully enclosed elements); Ctrl/Cmd+A all.
- Move: drag (snaps to the grid unless Shift; smart guides snap edges and centres to other elements and the
  viewport centre/edges within 3 px). Arrow keys nudge 1 px, Shift+arrows one grid step.
- Resize: handles on a single selected button or image. Images keep their texture aspect (the glyph rule), so a
  handle drag picks the nearest scale step; buttons resize freely.
- Rulers along the top and left, optional grid (**g**), selection outline: solid yellow when the position is exact
  on every client, dashed orange when it depends on the player's calibration (edge anchors).

## Panels

- **Documents**: screens and HUDs; `*` marks unsaved changes; a lock icon tooltip names who holds the edit lock.
- **Layers**: top-most first, nested groups indented; show/hide, lock/unlock (editor only), bring forward/send
  backward, double-click to rename.
- **Images**: every registered image with size and frame count; Use (adds an element), Replace (new PNG under the
  same key, placements keep working), delete (lists the documents that use it and asks), Upload PNG.
- **Properties**: a form per element type mapped one-to-one to YAML keys, validated against the shared JSON Schema
  after every change (problems listed under the form). Nothing selected shows the document's own settings.

## Toolbar

New screen/HUD, Templates (blank, main menu, confirm dialog, status HUD), Save (Ctrl+S), Download project;
Undo/Redo (Ctrl+Z / Ctrl+Shift+Z), Add image/text/button, Duplicate (Ctrl+D), Delete; align left/centre/right/
top/middle/bottom and distribute horizontally/vertically; **GUI-scale simulator** (window presets 854x480 to
3840x2160 at auto or forced scale, same `Window.calculateScale` rule as the client, same layout code as the server
checked by `schema/layout-vectors.json`); Fit; grid, snap and smart-guide toggles; button state preview
(normal/hover/pressed); frame-strip animation preview; light/dark theme; preview on a player and stop.

Copy/paste (Ctrl+C / Ctrl+V) works within the tab.

## Preview

Pick an online player and **Push preview**: the unsaved document opens for them (screens with the cursor, HUDs
as an extra layer). The status bar follows `preview-status`: pack building, player downloading, shown, or failed
(declined pack, offline).

## Export

"Download project" produces `uiforge-project.zip`: `screens/*.yml`, `huds/*.yml`, `images.yml`, `images/*.png`,
`lang/en.yml`, `pack/uiforge-pack.zip` and a README. Connected: the pack is the server's current build
(authoritative, SHA-1 stable). Standalone: `src/packbuilder.ts` builds it in the browser (same file layout; PNG
re-encoding is the browser's, so bytes differ from a server build) and also writes `glyphs.lock.yml`.

## Accessibility and layout

Every control is a real button/select/input with labels; the layer list is a listbox; the status bar is a live
region. Keyboard shortcuts never fire while typing in a field. Below 1000 px the panels stack under the canvas.
Colours follow the system scheme with a manual toggle.

## Tests

`npm test`: schema vectors shared with Java, example project validation, space decomposition over the whole single
range, allocator stability, advance formulas, the ascii grid against the extracted resource, zip CRCs, and the
layout vectors (570 placements across five viewports and three carriers) against the Java engine.
`npm run e2e`: Playwright smoke test of the built bundle in standalone mode (create, add, undo/redo, export).
