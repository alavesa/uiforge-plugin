# ADR 0006: Head-movement cursor: Recenter default, pick-up/place instead of drag

## Context
No client mod: there is no mouse position, no mouse release, and rotation arrives at ~20 Hz. Fixed by the brief:
the camera is held still and yaw/pitch deltas drive a cursor.

## Decision
`CameraLock` interface with three strategies, auto-selected: **RECENTER** (default when server internals
resolve): the player rides an invisible, no-gravity vehicle at their own position, movement packets are read at
the Netty handler, the rotation delta is accumulated into cursor coordinates, and a `ClientboundPlayerRotationPacket`
restores the centre orientation; the opaque backdrop glyph hides residual jitter. **CAMERA_PIN**: the camera is
pinned to a stationary entity while the hidden player keeps rotating; bytecode shows the client still sends
rotation packets, whether the picture stays still is measured in the Cursor Lab (VERIFY V4). **SLOT_GRID**:
a real inventory with slot elements for Bedrock/Geyser players and as the last resort.
Input mapping: left click = `ServerboundPunchPacket` (`PlayerInteractEvent` LEFT_CLICK_AIR / `PlayerArmSwingEvent`);
right click = `PlayerInteractEvent` RIGHT_CLICK_AIR, made possible by a hidden held item because an empty hand sends
nothing; scroll = held-slot change with wrap handling; sneak = precision; F / Q = close / shortcut.
Because mouse release does not exist, the editor uses **pick-up / place**: click grabs, moving the head moves the
element, click places; scroll resizes; sneak halves the step.

## Consequences
- Works on any vanilla client; input latency is one round trip plus the 20 Hz packet quantum, hidden by
  smoothing and one-tick extrapolation (Phase 3 benchmarks decide GLYPH vs DISPLAY rendering).
- Dragging, hover-and-hold and double-click do not exist; every interaction is designed around discrete clicks.
- Entering a session is invasive (vehicle, hidden item, gamemode-independent damage blocking), so state is
  snapshotted to disk before entry and restored on every exit path (ADR 0012, Phase 3).
