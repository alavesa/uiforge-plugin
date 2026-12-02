# Known limitations

What a vanilla client cannot do, and how UIForge works around each. Nothing here is fixable server-side; a client
mod would remove every row.

| Limitation | Why | Mitigation in UIForge |
|------------|-----|-----------------------|
| **No true mouse position** | the client sends camera rotation, never cursor coordinates | the camera is held still and yaw/pitch deltas drive a virtual cursor (RECENTER / CAMERA_PIN); calibrated sensitivity in GUI px per degree; sneak for precision |
| **No mouse-release event** | the protocol has press-type packets only (`Punch`, `UseItem`); nothing on release | no drag anywhere: editors use pick-up / place, scroll resizes, buttons use a timed pressed state |
| **Rotation arrives at ~20 Hz** | `ServerboundMovePlayerPacket` is sent once per client tick | 1€ filter or critically damped spring plus one-tick velocity extrapolation; GLYPH cursor redrawn only when the position changes; DISPLAY renderer uses client-side `teleport_duration` interpolation |
| **Right click with an empty hand sends nothing** | `Minecraft.startUseItem` skips empty stacks | every hotbar slot holds an invisible item (`uiforge:cursor_hand`, empty item model) during a session; restored afterwards |
| **Sneaking as a passenger dismounts** | `PlayerInput.shift` triggers `wantsToStopRiding` | the packet layer strips the shift flag before the server sees it and reads it as precision mode; `EntityDismountEvent` is cancelled as a second guard |
| **The server does not know GUI scale or window size** | no client option carries it | virtual canvas 320x180 (always fully visible); centre anchors are exact; edge anchors use per-player calibration (`/uiforge calibrate`, three clicks) or configured defaults, and the editors mark them as estimates; an optional core-shader module could make edges exact but is off because one failing core shader makes a 26.3 client drop every server pack |
| **Text colour has no alpha** | `TextColor` is RGB | opacity is baked into texture variants (one texture per distinct opacity) |
| **Glyph width follows height** | a bitmap glyph is scaled uniformly by its `height` | explicit widths that break the aspect ratio are warned about and drawn at the natural width; one-pixel-wide images repeat to fill (lines, fills) |
| **Vertical position quantised to the carrier scale** | title text is drawn at 4x, subtitle at 2x | screens default to the boss bar carrier (1x); horizontal placement uses quarter-unit space advances so it stays 1 px everywhere |
| **Reach above the carrier line** | ascent cannot exceed glyph height | boss bar carrier hangs from the top (unlimited downward reach); action bar content cannot start more than 255 px above its line; the layout reports it |
| **Positioned text is ASCII** | positioned text uses copies of the vanilla `ascii.png` grid | other characters render as `?` with a warning; images cover everything else |
| **Boss bars of other plugins shift ours** | the client stacks bars in insertion order | the packet watch counts foreign bars above ours and re-anchors; conflict strategies OVERRIDE / YIELD / SHARE for every carrier |
| **Every new glyph combination needs a pack rebuild and re-push** | fonts are static resources | append-only allocation, debounced deterministic rebuilds (same SHA-1 = no re-push), cursor glyphs pre-allocated per viewport bucket, hot reload through one stable pack UUID |
| **One failed pack download can make the client drop other server packs (26.3)** | client behaviour | the server verifies its own public URL reachability and never pushes a URL it has not served; clear FAILED/DECLINED states per player |
| **Camera pin visual stillness, clicks under a pinned camera, exact glyph top offsets for large ascents, boss bar frame sprite override, seat eye height** | need a real client | listed as VERIFY V2, V4, V9, V11–V14 in docs/VERSION_NOTES.md; the Cursor Lab measures what the server can; RECENTER stays the default and does not depend on them |
| **Folia** | one tick thread is assumed by the HUD diff engine and session registry | `folia-supported: false`; scheduler abstracted so support is an implementation change |
| **Bedrock (Geyser) players** | no camera trick works through Geyser | SLOT_GRID mode (chest inventory projection) is selected automatically |
| **DISPLAY cursor assumes 70° FOV** | FOV is a client setting | GLYPH is the default renderer; DISPLAY is opt-in and documented as approximate |
