# ADR 0013: Screens ride the boss bar carrier

## Context
A full-screen GUI must be drawn somewhere in the HUD. The title carrier is centred but the client scales it 4x
(subtitle 2x), which quantises every vertical position and glyph height to 4 px and makes small UI textures
blurry. The action bar is 1x but sits 68 px above the bottom edge, and a glyph can only reach upward by its own
height (ascent ≤ height ≤ 255), so it cannot cover the top of the screen. The boss bar name is drawn at 1x near
the top (y = 3 for the first bar) and glyphs can extend downward without limit through negative ascents.

## Decision
Screens default to the `BOSSBAR` carrier; `TITLE` remains selectable for coarse full-screen art. The screen's
background and elements hang from the first boss bar slot UIForge owns. The bar frame is hidden with a transparent
sprite override (VERIFY V2). The quarter-unit space font keeps horizontal placement at 1 px on all carriers, so the
choice only affects vertical resolution.

## Consequences
- Pixel-exact GUIs at any GUI scale, as long as the player's calibration (or the default) matches their window.
- Other plugins' boss bars shift ours down by 19 px per bar; the conflict strategy (ADR 0012, YAML_MODEL) handles
  it, and the runtime re-anchors by watching outbound boss bar packets.
- Boss bar text carries the whole screen as one component string (VERIFY V10 on length); if a client limit shows up,
  the layer is split across two slots 19 px apart.
