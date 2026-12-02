# Cursor engine

How a vanilla client gets a mouse cursor without a client mod, and what that costs (ADR 0006).

## Modes (`cursor.yml` `mode`, per-player override `/uiforge cursor mode`)

| Mode | How the camera is held | Input source | When chosen by `AUTO` |
|------|------------------------|--------------|-----------------------|
| `RECENTER` | the player sits on an invisible marker stand; every serverbound rotation packet is swallowed before the server applies it; when the client has drifted `recenter-degrees` from centre, a `ClientboundPlayerPositionPacket` with relative position flags and absolute rotation snaps it back; the client's `AcceptTeleportation` for that id is swallowed too and marks the point from which deltas are relative to the centre again | `ServerboundMovePlayerPacket$Rot` deltas read in the Netty handler (`nms/PacketInterceptor`) | default when the server internals resolved |
| `CAMERA_PIN` | the player sits on a stand and the client camera is pinned to a second, invisible stand at eye height (`ClientboundSetCameraPacket`); the client's `MouseHandler` keeps rotating the local player so rotation packets keep arriving; no correction needed | same | only when selected (the Cursor Lab reports whether it works for your clients, VERIFY V4/V13) |
| `SLOT_GRID` | no camera trick; the screen's buttons are projected onto a chest inventory by position | `InventoryClickEvent` | Bedrock/Geyser players, servers where internals did not resolve |

Yaw wrap-around is handled by `CursorMath.wrapDegrees`; pitch is clamped by the client itself.

## Input mapping

| Player does | Client sends | We see | Meaning |
|-------------|--------------|--------|---------|
| moves the mouse | `MovePlayer$Rot` (~20 Hz) | packet handler | cursor moves `sensitivity` px per degree |
| left click | `ServerboundPunchPacket` | `PlayerInteractEvent` LEFT_CLICK_AIR | click |
| right click | `ServerboundUseItemPacket` (only because every hotbar slot holds the hidden item) | `PlayerInteractEvent` RIGHT_CLICK_AIR | right click |
| scroll wheel | `SetCarriedItem` | `PlayerItemHeldEvent`, cancelled | scroll steps with 8→0 / 0→8 wrap handled |
| sneak | `PlayerInput` with `shift` | packet handler reads it and **strips** it (a sneaking passenger would dismount) | precision mode (`precision-multiplier`) |
| F (swap hands) | `PlayerAction` | `PlayerSwapHandItemsEvent`, cancelled | `keys.close` (default) |
| Q (drop) | `PlayerAction` | `PlayerDropItemEvent`, cancelled | `keys.shortcut` (editor) |

There is **no mouse-release packet** in the protocol, so nothing can be dragged. Editors use pick-up / place: click
to grab, move, click to drop; scroll resizes; sneak halves the step.

## Rendering (`renderer`)

- `GLYPH` (default): the cursor is one more image element on the screen's boss bar carrier, moved with space
  glyphs (x) and per-row ascent variants (y). All ascents for the viewport height are pre-allocated when the engine
  starts (and whenever a new viewport height bucket appears), so moving the cursor never rebuilds the pack.
  Smoothing: 1€ filter or critically damped spring, plus one-tick velocity extrapolation (`smoothing`).
- `DISPLAY`: a text display entity one block in front of the pinned camera carrying the cursor glyph, teleported
  every tick with `teleport_duration 1` so the client interpolates. Pixel mapping assumes the default 70° FOV; the
  server cannot know the real one, which is why GLYPH is the default.

## Safety

Before the body is frozen, the player's state is written to `players/<uuid>.yml` under `session` with `fsync`
(gamemode, position, vehicle, held slot, the nine hotbar stacks, flight, speeds, invulnerability, collision,
gravity, helper stand ids). It is restored on: screen close, quit, death, world change, teleport by anything else,
plugin disable, `/uiforge failsafe <player|all>`, after `safety.timeout-seconds` without input, and on the next join
if the file still has a `session` (crash recovery). During a session damage, item pickup, drops, inventory opening
and clicks, hand swaps and dismounting are cancelled; the hidden item is removed wherever it ended up.

## Calibration (`/uiforge calibrate`)

A Dialog explains the task, then a cursor session opens with clamping disabled. The player moves the cursor to the
left edge and clicks, then the right edge, then the bottom edge. Because the cursor is drawn in GUI pixels from the
screen centre, the raw positions are the viewport width and height directly. Confidence is the agreement between the
left and right distances. The result is stored in the player file and used for every edge-anchored element.

## Cursor Lab (`/uiforge lab [seconds]`)

Measures RECENTER (rotation packets per second, corrections sent, mean correction round trip, largest camera
deviation between corrections) and CAMERA_PIN (packets per second, whether a left click still arrives), then prints a
recommendation. Visual stillness of the pinned camera has to be judged by the operator; the lab says so.

## Performance

Per session per tick: two `DoubleAdder` drains, a handful of multiplications for the filters, one hit test over the
screen's elements and a render only when the cursor actually moved (the render is the glyph layout of the screen,
cached otherwise). No strings are built on the network thread; the Netty handler does three `instanceof` checks and
one MethodHandle call per packet.
