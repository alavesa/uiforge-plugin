# YAML model (schema 1)

All files live under `plugins/UIForge/`. Every file starts with `schema: 1`. The authoritative definition is
`schema/uiforge.schema.json`; this document explains the intent, the coordinate system and the rules that a
schema cannot express. The annotated example in `examples/project/` shows every feature in use.

```
plugins/UIForge/
  config.yml            server settings (pack hosting, web server, HUD carriers, editor, action policy)
  images.yml            image registry (key -> PNG, frame strips)
  cursor.yml            cursor engine defaults
  glyphs.lock.yml       GENERATED: deterministic codepoint allocation
  screens/<id>.yml      GUI screens (one per file, id == file name)
  huds/<id>.yml         HUD layers
  lang/<locale>.yml     strings for <lang:key>
  players/<uuid>.yml    per-player calibration, overrides and crash-recovery snapshot
  images/**.png         textures
  logs/web-audit.log    web server audit trail
  screens/.backups/     autosave rotation (editor)
```

## Versioning and migration

`schema` is an integer. The loader (`core/.../Migrations`) applies migrations `n → n+1` until the file reaches
`Brand.SCHEMA_VERSION`; a file newer than the plugin is refused with a clear message. Migrations are pure
functions on the parsed map and are unit-tested with before/after fixtures. Schema 1 has no migrations yet; the
hook exists so the first breaking change does not need a new mechanism.

## Coordinates

- **Canvas**: a virtual surface in GUI pixels, default `320 × 180`. Minecraft guarantees at least 320 × 240 GUI
  pixels at every scale (`Window.calculateScale`), so a 320 × 180 canvas is the region every 16:9 client sees in
  full. Larger canvases are allowed; parts outside the player's real viewport are simply off-screen for them.
- **Anchor**: the point of the canvas the element is attached to. `x`/`y` offset from the anchor point;
  the element's own anchor point is the same corner/centre (an element with `anchor: TOP_RIGHT` and
  `x: -4, y: 4` sits 4 px inside the top-right corner).
- **Exact vs estimated anchors**. All text carriers centre their text horizontally, so anything measured from the
  horizontal centre (`*_CENTER`) is pixel-exact on every client regardless of window size. `LEFT`, `RIGHT` and
  corner anchors need the real GUI width, which the server does not know (VERSION_NOTES, GUI scale). UIForge
  uses the player's calibration (`players/<uuid>.yml`) or `config.calibration.default-gui-*`, and the editor marks
  such elements with a dashed outline. Vertical anchors on HUD carriers are exact relative to the carrier's
  baseline (boss bar: top; action bar: bottom; title: centre) because the carrier itself is anchored by the client.
- **Groups** position their children relative to the group's anchor point; `z` of a child is added to the group's.
- **z**: higher draws later (on top) and wins hit testing. Ties are broken by document order.

## Screen background

`background.color` (#AARRGGBB) fills the whole viewport with the built-in 1x1 white image tinted to the colour,
using the colour's alpha as opacity; `background.image` is drawn centred at its natural size above the fill. With
`opaque: true` and no colour, the fill is black. The image key `uiforge_fill` is reserved for the built-in fill.
Backgrounds draw at z -1000/-999, below every element, and are never hit-tested.

## Elements

| type | required | notes |
|------|----------|-------|
| `image` | `image` | `width`/`height` default to the PNG size × `scale`; `scale` is quantised to `pack.scale-steps` |
| `text` | `text` | one line; use `max-width` to clip. Alignment is around the element's anchor point |
| `button` | `width`, `height` | `image` optional (invisible hit area). `states.hover/pressed/disabled` override image/tint/label colour and may play a sound. `permission` and `enabled-if` gate clicks; a gated button renders its `disabled` state |
| `slot` | `slot` | a real container slot. Used by SLOT_GRID cursor mode and for item pickers; in glyph modes only its hit area counts |
| `group` | `children` | moves children together; editor can collapse/lock it |

### Opacity and tint

- `tint` is applied through the text `color` field, which multiplies the texture (white = unchanged). Exact.
- `opacity` cannot use the colour field (text colour has no alpha, VERSION_NOTES). The pack builder bakes a
  texture variant with scaled alpha per distinct `opacity` value, so each distinct value costs one more texture;
  the validator warns above 8 distinct opacities per image.

### Animation

`animation.ticks-per-frame` advances a frame-strip image. Each frame is its own glyph; the renderer swaps the
glyph codepoint, nothing else changes, so the diff engine sends one component per frame change. A 60-frame
animation at 1 tick per frame is legal but costs 60 providers and 20 packets per second: the validator warns.

### Button states

There is no mouse-release packet, so **pressed** is a timed state (`states.pressed.ticks`, default 4) shown after a
click. **hover** is driven by the cursor position every tick and is free (diff engine only sends on change).

## Actions

Executed in order on the main thread. `command` runs as the player with their permissions, `run-as-console`
runs with console permissions and is refused unless `config.actions.allow-run-as-console` is true **and** the
clicker has `uiforge.admin`. `open-screen` closes the current screen first (one screen per player). Every
action string goes through placeholder expansion; `{var:...}` values are escaped so they can never inject
extra command arguments (quotes and backslashes are stripped, whitespace collapsed).

## Expressions (`visible-if`, `enabled-if`)

A deliberately small boolean language, parsed once at load, evaluated per refresh without allocation:

```
expr     := or
or       := and ( '||' and )*
and      := unary ( '&&' unary )*
unary    := '!' unary | primary
primary  := '(' expr ')' | comparison | call | literal
comparison := value ( '==' | '!=' | '<' | '<=' | '>' | '>=' ) value
value    := call | literal
call     := has_permission(str) | var(str) | world() | player_name() | gamemode() | time_of_day() | online_players()
literal  := 'string' | number | true | false
```

`var(name)` reads a variable from the registered providers (plugin API: `VariableProvider`). Unknown variables
are the empty string. Numbers compare numerically when both sides parse as numbers, otherwise as strings. There
are no loops, assignments, method calls or reflection: the grammar above is the whole language.

## Placeholders in text

`<lang:key>` is replaced from `lang/<locale>.yml` (per-player locale when available, else `config.locale`).
`{var:name}` is replaced from the variable providers at `refresh-ticks` intervals. Both are resolved before the
glyph layout so the layout engine only ever sees final strings.

## HUD carriers

| carrier | vanilla slot | capacity | behaviour |
|---------|--------------|----------|-----------|
| `BOSSBAR` | boss bar name | `config.hud.bossbar-slots` per player, 19 px apart from y = 12 | always visible, best for top HUDs; bar frame hidden by a sprite override |
| `ACTION_BAR` | overlay message | 1 per player | bottom centre; refreshed every 40 ticks so it never fades; other plugins' action bars collide here |
| `TITLE` / `SUBTITLE` | title / subtitle | 1 each | centre, scaled 4× / 2×; used for full-screen GUIs and the opaque backdrop |

`AUTO` picks by the dominant anchor of the layer's elements (TOP → BOSSBAR, BOTTOM → ACTION_BAR, CENTER → TITLE)
for HUDs. **Screens always default to BOSSBAR** (ADR 0013): the boss bar name is drawn at 1x, its text can extend
downward without limit through negative ascents, and horizontal placement is pixel-exact. TITLE renders at 4x,
so vertical positions and heights round to 4 px there; ACTION_BAR text can reach at most 255 px upwards.

### Glyph geometry rules the layout enforces

- **Widths follow heights.** A font glyph keeps the texture's aspect ratio, so `width` without a matching `height`
  is drawn at the natural width and the editor warns. Images one source pixel wide are the exception: they are
  repeated to fill the requested width (lines, bars, fills), one glyph per natural width.
- **Vertical resolution = carrier scale.** 1 px on boss bar and action bar, 2 px on subtitle, 4 px on title.
- **Horizontal resolution is always 1 px**: the space font carries quarter-unit advances for the scaled carriers.
- **Tall renderings are tiled** into slices of at most 255 glyph px (`pack.max-glyph-height`); seams may be off by
  one pixel after rounding. An image cannot render taller than 255 px per source row.
- **Positioned text is ASCII only.** Text at a y offset uses a copy of the vanilla `ascii.png` font at another
  ascent; characters outside that 16x16 grid are replaced with `?` and a warning is raised. Text height is 8 px
  (integer multiples arrive with text scaling in a later schema version).
- **Reach.** A glyph's ascent must not exceed its height, so an element cannot start more than its own height above
  the carrier's text line. The layout reports this as an error with the fix (move down or use BOSSBAR).

### Conflicts with other plugins

The runtime watches outbound carrier packets (nms module). When another plugin writes to a carrier UIForge owns
for a player, `config.hud.conflict.strategy` applies:

- `OVERRIDE`: resend ours immediately (theirs is never seen).
- `YIELD`: hide ours for `yield-ticks` after each foreign write, then come back.
- `SHARE` (default): boss bars can coexist (ours take extra slots, theirs stay visible); on the action bar and titles
  SHARE behaves like YIELD.

Layers compete among themselves by `priority`, then by id.

## Pack build rules (what the validator enforces)

- PNG magic bytes, IHDR dimensions ≤ 4096 × 4096, file ≤ 8 MiB, 8-bit RGBA/RGB/palette, no APNG chunks.
- Rendered glyph height ≤ `pack.max-glyph-height` (255); taller renderings are sliced into vertical tiles that the
  layout engine stacks with per-tile ascents.
- Total provider entries ≤ `pack.max-providers`, zip ≤ `pack.max-size-mb`. Errors name the file and element
  (`screens/main_menu.yml#elements[3].scale`).
- Codepoints come from `glyphs.lock.yml` and are never reused. Keys are
  `<image>@<height>@<ascent>#<frame>[~<opacity>]` (rendered height in glyph px, not a scale factor, so two scales
  that round to the same height share a glyph). Deleting an image keeps its codepoint reserved so old client-side
  caches cannot show the wrong image. Space glyph keys are the signed advance in px, whole or quarter.

## Player files

`players/<uuid>.yml` holds `calibration` (measured GUI size + confidence), personal `cursor` overrides and,
only while a cursor session is active, `session`: the state snapshot written **before** the session begins
(gamemode, position, vehicle, held slot, held item, flight, speeds, invulnerability, collidable, gravity). It is
deleted after a clean restore; its presence on join triggers restoration, which is the crash-recovery path.
