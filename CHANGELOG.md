# Changelog

## 1.0.0 (2026-12-01)

First release, built for Paper 26.3 / Java 25.

- Runtime: YAML screens and HUDs rendered through a generated resource pack (bitmap glyphs + quarter-unit space
  advances), boss bar / action bar / title carriers with diff-based updates, conflict handling, variables, actions.
- Cursor engine: head-movement cursor with RECENTER (default), CAMERA_PIN and SLOT_GRID strategies, Netty packet
  layer through MethodHandles, hidden-item right click, scroll and key mapping, 1€/spring smoothing, per-player
  state snapshot and restore on every exit path, calibration, Cursor Lab.
- In-game editor on Paper Dialogs: pick-up/place, resize, property panels, toolbar, undo/redo, autosave, locks.
- Web editor (Vite + TypeScript, bundled, offline): canvas, layers, properties, image library, GUI-scale
  simulator, templates, live sync protocol v1, in-game preview, project export with an in-browser pack builder.
- Embedded web server with one-time login links, sessions, CSRF, origin checks, rate limits, audit log.
- Public API for other plugins: screens, variables, pack merge.

Known limitations and the list of client-side behaviours not yet verified on a real 26.3 client are in
`docs/KNOWN_LIMITATIONS.md` and `docs/VERSION_NOTES.md`.
