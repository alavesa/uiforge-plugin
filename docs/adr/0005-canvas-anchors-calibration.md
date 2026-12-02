# ADR 0005: Virtual canvas, anchors and per-player calibration

## Context
The server does not know the client's GUI scale or window size (VERSION_NOTES). Text carriers centre their
content, so horizontal-centre placement is exact but edges are not.

## Decision
Layout in a virtual canvas (default 320 × 180, the guaranteed-visible region). Nine anchors; the `*_CENTER`
anchors are exact, side and corner anchors are computed from an estimated GUI width/height per player.
Estimates come from `/uiforge calibrate`: a Dialog explains the task, then the cursor engine asks the player to
look at the left edge, the right edge and the top edge of their screen and click; the yaw/pitch deltas between
clicks, combined with the known angular size of the vanilla FOV at the player's current FOV setting (read from
the `fov` the client applies, defaulting to 70°), give GUI width and height in pixels, stored with a confidence
value. Until calibrated, `config.calibration.default-gui-*` is used and the editor marks edge-anchored elements.
An optional core-shader module (off by default, Phase 7 docs) can make edge anchors exact by reading marker
colours in a vertex shader; it is isolated because one bad core shader makes a 26.3 client drop every server pack.

## Consequences
- Designers get exact centre layouts without any setup, and edge layouts after a 20-second calibration.
- The web editor's GUI-scale simulator uses the same anchor math (shared test vectors), so what it shows at
  "1920×1080 @ scale 3" is what a calibrated player with that window sees.
- Window resizes after calibration are not detected; the player can recalibrate at any time.
