# ADR 0007: Glyph rendering: bitmap providers, space advances, codepoint lock file

## Context
Images, GUIs and HUDs are drawn as text (fixed by the brief). Positioning needs sub-pixel-free control on
both axes, scaling, stable identifiers and strict pack limits.

## Decision
- **X**: a `space` provider font (`uiforge:space`) with advances ±1, ±2, ±4 … ±1024 GUI px. Any integer offset is
  the binary decomposition of its magnitude, so at most 11 characters move the pen anywhere. Advances are floats
  in 26.3 but we only emit integers.
- **Y**: `ascent` per provider entry. Every distinct (image, scale, y-offset, frame, opacity) combination is one
  provider entry; the builder generates only the combinations actually used by loaded screens/HUDs, deduplicates,
  and quantises scale to `pack.scale-steps`.
- **Scale**: `height` per entry (the client scales the PNG cell to `height`). Renderings taller than 255 px are
  sliced into tiles.
- **Codepoints**: allocated append-only from U+E000 upwards, then plane 15, recorded in `glyphs.lock.yml`. The key
  encodes the combination so a rebuild reproduces the same mapping byte for byte; existing placement strings never
  change when images are added.
- **Shadow/colour**: `shadow_color` 0 on every glyph component; `color` white unless tinted; opacity baked into
  texture variants because text colour has no alpha.
- Fonts: `uiforge:ui` (bitmaps), `uiforge:space` (advances). Other plugins merge through the public API, which
  reserves them a codepoint range and namespace and rejects collisions.

## Consequences
- Pixel-exact placement relative to the carrier's centre; no shaders required.
- Pack size grows with distinct combinations; the validator enforces `max-providers` and warns on waste.
- Strings are opaque PUA sequences; the editor and runtime cache the built `Component`s and never concatenate per tick.
