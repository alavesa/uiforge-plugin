# Version notes: Minecraft 26.3 / Paper 26.3 / Java 25

Everything below was checked on 2026-12-01 against real artifacts, not memory:

| Artifact | Source |
|----------|--------|
| Paper API | `io.papermc.paper:paper-api:26.3.build.258-stable` (repo.papermc.io), `javap` on the jar |
| Paper server | Paper 26.3 server jar (`versions/26.3/paper-26.3.jar`), `javap` |
| Vanilla client | 26.3 client jar from piston-meta (`version.json` `build_time` 2026-09-15), `javap` + `unzip -p` |
| Adventure | `net.kyori:adventure-api:5.2.0` (the version paper-api 26.3 depends on) |
| Toolchain | JDK 26.0.1 (builds with `--release 25`), Gradle 9.9.1 wrapper, Node 24.13, npm 11.6 |

Legend: **verified** = read from the artifact; **client-verified** = additionally seen working on a real 26.3
client in earlier projects on this machine; `VERIFY(26.3)` = plausible but not yet proven, isolated behind an
adapter and listed at the end.

## Plugin descriptor

- File: `paper-plugin.yml` (not `plugin.yml`). **verified** (the sibling Phone plugin loads on Paper 26.3 with it).
- `api-version: '26.3'`. **verified**.
- Java: `version.json` says `"java_version": 25`; Paper 26.3 requires Java 25. **verified**.
- `folia-supported: false` declared explicitly (see ADR 0009).
- `PluginLoader` / `MavenLibraryResolver` exist (`io.papermc.paper.plugin.loader.PluginLoader#classloader(PluginClasspathBuilder)`,
  `MavenLibraryResolver#addDependency/addRepository`, `MAVEN_CENTRAL_DEFAULT_MIRROR`). **verified**, but **not used**:
  every library UIForge needs ships with the server (ADR 0001, 0003).

## Resource pack

- `version.json` → `"pack_version": {"resource_major": 97, "resource_minor": 1, "data_major": 121, "data_minor": 0}`. **verified**.
- `pack.mcmeta` written by the builder:
  ```json
  {"pack": {"description": "UIForge generated pack", "pack_format": 97, "min_format": [97, 1], "max_format": [97, 1]}}
  ```
  `pack_format` is the legacy integer field; `min_format`/`max_format` are the `[major, minor]` range fields of
  26.x. Writing all three keeps older tooling readable. **client-verified** for format 97 packs (Phone, Radio, CCTV).
- Server-side libraries present in `libraries/` of a Paper 26.3 install: gson 2.14.0, snakeyaml 2.2,
  netty 4.2.16.Final including `netty-codec-http` (HTTP codec + `websocketx` server handshaker). **verified**.

### Font providers (`assets/<ns>/font/<name>.json`)

- Provider types registered in `GlyphProviderType`: `bitmap`, `space`, `unihex`, `reference`. **verified**.
  (`ttf` is still a class, `TrueTypeGlyphProviderDefinition`, but it is not in the type enum of the client jar; UIForge does not use it.)
- `bitmap` fields: `type`, `file`, `height` (default 8), `ascent`, `chars` (array of strings, equal length rows). **verified** (`BitmapProvider$Definition`).
  - Loader rejects `ascent > height` ("Ascent N higher than height M") and makes the **whole font** fail. **verified** in bytecode, **client-verified**.
  - Glyph `height` may differ from the PNG cell height: the client scales the cell to `height`. **client-verified**.
  - Advance of a bitmap glyph = `(int)(0.5 + width * height / rows) + 1` where `width` = last column with alpha > 0. **verified**.
  - Glyphs are packed into 256 px atlases: keep rendered `height` ≤ 255. **client-verified**. The builder slices taller images.
  - Negative `ascent` is accepted by the codec (plain int, only the upper bound is checked). Extreme values: `VERIFY(26.3)` (see list).
- `space` fields: `type`, `advances` (map codepoint → **float**, `Codec.FLOAT`). **verified** (`com.mojang.blaze3d.font.SpaceProvider$Definition`).
  Negative and fractional advances are accepted by the codec. Vanilla uses `" ": 4`, `"‌": 0`.
- `reference` fields: `type`, `id`; optional `filter: {uniform: bool, jp: bool}`. **verified**. **Do not use** `reference`
  providers from a server pack: 26.3 clients lose a glyph after a second reload (seen on the rig with Intercom).
- A space character in a custom font without a `space` entry renders as a missing-glyph box: the UIForge fonts
  always include their own advances. **client-verified**.
- Vanilla `include/default.json`: `ascii.png` provider has `ascent: 7`, default height 8, a 16x16 `chars` grid
  (extracted into `core/src/main/resources/uiforge/font/ascii_chars.json`); `accented.png` uses ascent 10 / height 12.
  **verified**. UIForge's positioned text fonts point at `minecraft:font/ascii.png` with other ascents.
- Glyph placement model used by the layout: a bitmap glyph's top edge is at `lineY + (7 - ascent)` glyph units,
  consistent with ascii glyphs (ascent 7) starting at the line's y. Exact offsets for ascents far from 7:
  `VERIFY(26.3)` V9.
- Text drawn under a scaled pose (title 4x, subtitle 2x) scales every advance, including space-provider advances,
  by the same factor: a 0.25 advance is one screen pixel at 4x. **verified** (plain matrix scale in `extractTitle`).

### Item models (only for the hidden cursor-hand item)

- Item definitions live in `assets/<ns>/items/<name>.json`: `{"model": {"type": "minecraft:model", "model": "..."}}`. **verified** (vanilla `items/paper.json`).
- Model types registered in `ItemModels`: `model`, `empty`, `composite`, `condition`, `select`, `range_dispatch`, `special`, `bundle/selected_item`. **verified**.
  UIForge writes `items/cursor_hand.json` = `{"model": {"type": "minecraft:empty"}}`.
- Data component names: `minecraft:item_model`, `minecraft:item_name`, `minecraft:custom_model_data`, `minecraft:tooltip_display`,
  `minecraft:dyed_color`, `minecraft:max_stack_size`. **verified** (`DataComponents` strings).
  Paper API: `ItemStack#setData(DataComponentTypes.ITEM_MODEL, Key)`. **verified** (`io.papermc.paper.datacomponent.DataComponentTypes` in the API jar).

## Text components

- Style JSON fields: `color`, `shadow_color`, `bold`, `italic`, `underlined`, `strikethrough`, `obfuscated`,
  `click_event`, `hover_event`, `insertion`, `font`. **verified** (`Style$Serializer`).
- `color` is **RGB only** (`TextColor` formats `#%06X`; named colours or `#RRGGBB`). There is no alpha in text colour.
  Consequence: element **opacity cannot be done with the colour field**; UIForge bakes alpha into texture variants (ADR 0007).
- `shadow_color` uses `ExtraCodecs.ARGB_COLOR_CODEC` (int ARGB, or `[r,g,b,a]` floats). **verified**.
  Disabling the shadow = `shadow_color` = `0x00000000`. **client-verified** (also for bitmap glyphs).
- Adventure 5.2.0: `Component#shadowColor(ARGBLike)`, `ShadowColor.none()`, `ShadowColor.shadowColor(int argb)`. **verified**.
- Tint: `color` multiplies the bitmap glyph texture (white = unchanged). **client-verified** (Lighting/Phone used tinted glyphs).

## HUD carriers (client layout, from `net.minecraft.client.gui.Hud` and `BossHealthOverlay`)

| Carrier | Where the text is drawn | Notes |
|---------|-------------------------|-------|
| Boss bar name | centred, first bar at y = 12, next bar every `10 + lineHeight(9)` = 19 px, no more bars once y reaches `guiHeight / 3` | **verified** constants 12, 10 and the `/ 3` limit. The client always draws the 182 px bar frame under the name; UIForge hides it by overriding the `boss_bar` GUI sprites with transparent PNGs in its pack (`VERIFY(26.3)` V2). |
| Action bar (overlay message) | centred, baseline `guiHeight - 68` | **verified** constant 68; the message fades after 60 ticks unless re-sent, so UIForge re-sends every 40 ticks while a layer is visible. |
| Title | centred at `guiWidth/2, guiHeight/2 - 10`, scale 4 | **verified** offsets `-10`; scale factor 4 is vanilla behaviour, `VERIFY(26.3)` exact factor in `extractTitle`. |
| Subtitle | centred at `guiHeight/2 + 5`, scale 2 | **verified** offset `+5`; scale factor 2 `VERIFY(26.3)`. |

Paper/Adventure API for them: `Audience#showBossBar/hideBossBar(BossBar)`, `Audience#sendActionBar(Component)`,
`Audience#showTitle(Title)`, `Audience#sendTitlePart`, `clearTitle`, `resetTitle`. **verified**.
Client packet classes: `ClientboundBossEventPacket`, `ClientboundSetActionBarTextPacket`, `ClientboundSetTitleTextPacket`,
`ClientboundSetSubtitleTextPacket`, `ClientboundSetTitlesAnimationPacket`, `ClientboundClearTitlesPacket`. **verified**.

## GUI scale

- `Window#calculateScale(int guiScale, boolean forceUnicode)`: increases the scale while `width/(scale+1) >= 320`
  and `height/(scale+1) >= 240`. So the GUI-scaled viewport is always at least **320 × 240**, and on a 16:9 window the
  height is at least 180 of visible 16:9 content. **verified**. This is why the virtual canvas defaults to 320 × 180.
- The server never learns the GUI scale or window size: `ClientOption` has SKIN_PARTS, CHAT_COLORS_ENABLED, CHAT_VISIBILITY,
  LOCALE, MAIN_HAND, VIEW_DISTANCE, TEXT_FILTERING_ENABLED, ALLOW_SERVER_LISTINGS, PARTICLE_VISIBILITY and nothing about the screen. **verified**.

## Dialog API (Paper)

Package `io.papermc.paper.dialog` + `io.papermc.paper.registry.data.dialog`. **verified**:

- `Dialog.create(Consumer<RegistryBuilderFactory<Dialog, DialogRegistryEntry.Builder>>)`; `DialogRegistryEntry.Builder#base(DialogBase)#type(DialogType)`.
- `DialogBase.builder(Component title)#externalTitle#canCloseWithEscape#pause#afterAction(DialogBase.DialogAfterAction)#body(List<DialogBody>)#inputs(List<DialogInput>)#build()`.
- Bodies: `DialogBody.plainMessage(Component[, int width])`, `DialogBody.item(ItemStack)...`.
- Inputs: `DialogInput.text(key, label)` builder (`width`, `initial`, `maxLength`, `multiline`), `DialogInput.numberRange(key, label, start, end)` (`step`, `initial`, `labelFormat`),
  `DialogInput.bool(key, label)`, `DialogInput.singleOption(key, label, List<OptionEntry>)`.
- Types: `DialogType.notice()`, `confirmation(yes, no)`, `multiAction(List<ActionButton>)` builder (`exitAction`, `columns`), `dialogList`, `serverLinks`.
- Buttons: `ActionButton.builder(label)#tooltip#width#action(DialogAction)`.
- Actions: `DialogAction.customClick(Key, BinaryTagHolder)` → `PlayerCustomClickEvent` (`getIdentifier()`, `getDialogResponseView()` with `getText/getBoolean/getFloat`), or
  `DialogAction.customClick(DialogActionCallback, ClickCallback.Options)`; `DialogAction.commandTemplate(String)`; `DialogAction.staticAction(ClickEvent)`.
- Showing: `Audience#showDialog(DialogLike)` (CraftPlayer implements it). Packets: `ClientboundShowDialogPacket`, `ClientboundClearDialogPacket`, `ServerboundCustomClickActionPacket`. **verified**.
- Client behaviour relevant to the editor (**client-verified** 2026-11-17): no packet when a dialog closes; Escape runs the exit action; text inputs reset to `initial` on every `showDialog`; `after_action: none` keeps the dialog open; label glyphs can draw above their 20 px button.

## Input events and packets

| Input | Client sends | Paper event | Status |
|-------|--------------|-------------|--------|
| Head movement | `ServerboundMovePlayerPacket$Rot` (or `$PosRot`), every tick while a passenger, ~20 Hz | `PlayerMoveEvent` (rotation-only moves included) | **verified** (`LocalPlayer.sendChanges` sends `Rot` when `isPassenger`) |
| Left click on air | `ServerboundPunchPacket` (singleton, **no hand field**; `ServerboundSwingPacket` no longer exists) | `PlayerInteractEvent` LEFT_CLICK_AIR + `PlayerArmSwingEvent(EquipmentSlot)` | **verified** (`ServerGamePacketListenerImpl#handlePunch`) |
| Left click on entity | `ServerboundAttackPacket(int entityId)` | `PrePlayerAttackEntityEvent` / `EntityDamageByEntityEvent` | **verified** class; UIForge keeps no entity under the crosshair |
| Right click, empty hand, air | **nothing** (`Minecraft.startUseItem` skips empty stacks) | none | **verified** → hidden held item (cursor.yml `right-click.hidden-item`) |
| Right click, item in hand, air | `ServerboundUseItemPacket(hand, sequence, yRot, xRot)` | `PlayerInteractEvent` RIGHT_CLICK_AIR | **verified** (`handleUseItem` → `callPlayerInteractEvent`); the packet carries the exact rotation at click time |
| Scroll wheel | `ServerboundSetCarriedItemPacket(slot)` | `PlayerItemHeldEvent(previousSlot, newSlot)` | **verified** |
| Sneak | `ServerboundPlayerInputPacket(Input)` and `ServerboundPlayerCommandPacket` | `PlayerInputEvent#getInput().isSneak()`, `PlayerToggleSneakEvent` | **verified** |
| Swap hands (F) | `ServerboundPlayerActionPacket` SWAP_ITEM_WITH_OFFHAND | `PlayerSwapHandItemsEvent` (cancellable) | **verified** |
| Drop (Q) | `ServerboundPlayerActionPacket` DROP_ITEM | `PlayerDropItemEvent` (cancellable) | **verified** |
| WASD/jump | `ServerboundPlayerInputPacket` | `PlayerInputEvent` | **verified** |
| Mouse release | — | — | **does not exist** in the protocol (Known Limitations) |

## Rotation correction (Strategy A, Recenter)

- `ClientboundPlayerRotationPacket(float yRot, boolean relativeY, float xRot, boolean relativeX)`: rotation-only correction, no position. **verified**.
- `ClientboundPlayerPositionPacket(int id, PositionMoveRotation, Set<Relative>)` with `Relative` = X, Y, Z, Y_ROT, X_ROT, DELTA_X, DELTA_Y, DELTA_Z, ROTATE_DELTA
  (`Relative.ALL`, `ROTATION`, `DELTA` sets). **verified**. Paper API equivalent: `Player#teleport(Location, TeleportFlag...)` with `TeleportFlag.Relative.YAW/PITCH/X/Y/Z/VELOCITY_*`. **verified**.
- Paper API: `Player#setRotation(float yaw, float pitch)` exists (sends a rotation packet without teleport bookkeeping). **verified** in the API jar.
- Server names for the Netty injector (`nms/MojangNames.java`): `CraftPlayer#getHandle()`, `ServerPlayer.connection` (field, `ServerGamePacketListenerImpl`),
  `ServerCommonPacketListenerImpl.connection` (field, `Connection`), `Connection.channel` (field), pipeline handler `packet_handler`
  (other names present: `splitter`, `decoder`, `encoder`, `prepender`, `bundler`, `unbundler`, `compress`, `decompress`, `inbound_config`, `outbound_config`, `timeout`). **verified**.
- `ServerboundMovePlayerPacket#getYRot(float)`, `#getXRot(float)`, `#hasRotation()`, `#hasPosition()`. **verified**.

## Camera pin (Strategy B)

- `ClientboundSetCameraPacket(Entity)`; Paper: `Player#setSpectatorTarget(Entity)` (works outside spectator mode on Paper), `PlayerStartSpectatingEntityEvent`, `PlayerStopSpectatingEntityEvent`. **verified** classes.
- `MouseHandler#turnPlayer` always calls `LocalPlayer#turn(dx, dy)` and never consults `Minecraft#getCameraEntity`, so **mouse deltas keep rotating the player entity while the camera is pinned**, and `LocalPlayer.sendChanges` keeps sending `Rot` packets (seen on the rig: "sends Rot every tick while passenger, whatever the camera entity"). **verified** in bytecode.
  Whether the pinned camera stays visually still while the hidden player rotates: `VERIFY(26.3)`, measured by the Cursor Lab in Phase 3.

## Display entities (DISPLAY cursor renderer)

- Paper API `org.bukkit.entity.Display#setTeleportDuration(int)`, `#setInterpolationDuration(int)`, `#setInterpolationDelay(int)`, `#setBillboard(Billboard)`, `#setBrightness`, `#setViewRange`;
  `TextDisplay#text(Component)`, `#setBackgroundColor(Color)`, `#setSeeThrough`, `#setShadowed`, `#setDefaultBackground`, `#setTextOpacity(byte)`. **verified**.
- Server data accessor `Display.DATA_POS_ROT_INTERPOLATION_DURATION_ID` (teleport duration) exists. **verified**. Entity metadata indices did not change 26.2 → 26.3. **verified** earlier.
- Item displays render item models rotated 180° about Y. **client-verified**.

## Resource pack delivery

- Adventure: `Audience#sendResourcePacks(ResourcePackRequest)`, `ResourcePackRequest.resourcePackRequest().packs(...).replace(bool).required(bool).prompt(Component).callback(ResourcePackCallback)`,
  `ResourcePackInfo.resourcePackInfo(UUID id, URI uri, String sha1Hash)`; `Audience#removeResourcePacks(UUID...)`. **verified**.
- Bukkit: `Player#addResourcePack(UUID, url, byte[] hash, prompt, force)`, `removeResourcePack(UUID)`, `removeResourcePacks()`, `getResourcePackStatus()`. **verified**.
- `PlayerResourcePackStatusEvent#getID()` (UUID) + `Status`: `SUCCESSFULLY_LOADED, DECLINED, FAILED_DOWNLOAD, ACCEPTED, DOWNLOADED, INVALID_URL, FAILED_RELOAD, DISCARDED`. **verified**.
- Packets: `ClientboundResourcePackPushPacket`, `ClientboundResourcePackPopPacket`, `ServerboundResourcePackPacket$Action`. **verified**.
- Client behaviour (**client-verified** on this machine): one failed pack download makes the client drop most other server packs; one failing core shader drops **all** server packs. UIForge therefore never ships core shaders by default (the optional edge-anchor shader module is off and documented as risky).

## Runtime facts checked in Phase 2 (boot on a local Paper 26.3 server, 2026-12-01)

- `JavaPlugin#registerCommand(String, String, Collection<String>, BasicCommand)` registers `/uiforge` from `onEnable`. **verified** (console `uiforge list|pack status|info` answered).
- `Audience#sendResourcePacks(ResourcePackRequest)` with `ResourcePackInfo.resourcePackInfo(UUID, URI, sha1)`, `replace(true)`,
  `required(bool)`, `prompt(Component)` compiles against Paper 26.3 and is what `PackDelivery` sends. **verified** (compile; no client in the boot test).
- `PlayerResourcePackStatusEvent#getID()` is used to filter our pack UUID. **verified** (API).
- Pack hosting: Netty 4.2.16 `MultiThreadIoEventLoopGroup(int, ThreadFactory, IoHandlerFactory)` + `NioIoHandler` + `HttpServerCodec`
  + `HttpObjectAggregator` serve `GET /pack/<sha1>.zip` with the SHA-1 as ETag; `curl` of the boot server returned 200 with
  byte-identical content (sha1 `d0d8c4a2…`). **verified**.
- The generated `pack.mcmeta`, `font/ui.json`, `font/space.json`, `font/text/*.json` and `items/cursor_hand.json` are produced
  with the field names listed above. Whether a 26.3 client accepts this exact pack: `VERIFY(26.3)` V11, closed by the Phase 3
  client rig run.
- Adventure `BossBar.bossBar(Component, float, Color, Overlay)`, `Audience#showBossBar/hideBossBar`, `sendActionBar`,
  `sendTitlePart(TitlePart.TIMES, Title.Times.times(Duration...))`, `clearTitle` compile and are used by `PlayerHud`. **verified** (API).

## Cursor engine facts checked in Phase 3 (javap on the Paper 26.3 server jar, 2026-12-01)

- `ServerboundAcceptTeleportationPacket(int id, double x, double y, double z, float yRot, float xRot)` with `int id()`: the
  accept packet carries the client's position and rotation in 26.3. **verified**. Only the id is used.
- `ClientboundBossEventPacket` keeps `private final UUID id` and `private final Operation operation`, with the add operation
  as nested class `AddOperation` and the remove operation as the static `REMOVE_OPERATION` singleton. **verified**; read
  through `setAccessible` (the server is on the class path, no module boundary).
- `ClientboundBundlePacket#subPackets()` (from `BundlePacket`) lets the outbound watch see bundled packets. **verified**.
- `Input` record components in constructor order: `forward, backward, left, right, jump, shift, sprint`; `ServerboundPlayerInputPacket#input()`
  and the single-argument constructor. **verified**. The sneak flag is `shift`.
- `org.bukkit.event.entity.EntityDismountEvent` is cancellable; `ArmorStand#setMarker/setCanMove/setCanTick`,
  `Entity#setVisibleByDefault`, `Player#showEntity(Plugin, Entity)`. **verified**.
- `ItemStack#setData(DataComponentType.Valued<T>, T)` exists; the hidden item sets `ITEM_MODEL`, an empty `ITEM_NAME`,
  `TOOLTIP_DISPLAY(hideTooltip)`, `MAX_STACK_SIZE 1`. **verified** (API).
- `MultiThreadIoEventLoopGroup`/`NioIoHandler` (Netty 4.2) used for the web server. **verified**.
- `PacketInterceptor` binds every handle at construction; the startup probe constructs it, so a missing name shows up in the
  log at enable time instead of on the first click.

## Threading / scheduler

- Folia schedulers exist in the API (`GlobalRegionScheduler`, `AsyncScheduler`, `EntityScheduler`, `RegionScheduler`). **verified**. UIForge abstracts the scheduler but declares `folia-supported: false` (ADR 0009).

## Measured

- `PerformanceBenchmarkTest`: 50 cursor sessions, each tick = 1€ filter + extrapolation + full layout + glyph render of the
  example screen with the cursor element: 1.35 ms per tick in total, 0.027 ms per session (JDK 26, Intel Mac). The runtime
  renders only when the cursor moved; the hot path allocates the layout list and glyph spans per render, which is where a
  future optimisation would go. The brief's 0.3 ms per player per tick budget holds with margin.

## VERIFY(26.3) list (to be closed on the client rig in the phase named)

| # | What | Phase | Adapter |
|---|------|-------|---------|
| V1 | Very negative bitmap `ascent` (below −128) renders at the expected offset | 1/2 | `GlyphLayout` clamps to the tested range until closed |
| V2 | Boss-bar frame can be hidden by overriding the `boss_bar` GUI sprites in the pack (`assets/minecraft/textures/gui/sprites/boss_bar/*.png`) | 2 | `BossBarCarrier.hideFrame` flag |
| V3 | Exact title / subtitle scale factors (expected 4 and 2) | 2 | `TitleCarrier.scale` constants |
| V4 | Camera-pin: pinned camera stays visually still while the hidden player keeps sending `Rot` packets | 3 | `CameraLock` strategy B, Cursor Lab |
| V5 | Hotbar slot wrap-around behaviour of scrolling past slot 8 / 0 (client clamps vs wraps) | 3 | `ScrollInput` |
| V6 | Dialog shown while a cursor session is active does not release the mouse grab in a way that breaks recenter | 4 | `EditorDialogs` |
| V7 | Text display `teleportDuration` interpolation smoothness at 20 Hz for the DISPLAY renderer | 3 | `DisplayCursorRenderer`, Cursor Lab |
| V8 | `Player#setSpectatorTarget` outside spectator mode on Paper 26.3 | 3 | `CameraLock` strategy B |
| V9 | Glyph top = `lineY + (7 - ascent)` holds for large negative ascents (full-screen panels hang from the boss bar line) | 2 | `GlyphLayout.ASCENT_BASE` |
| V10 | Boss bar name components accept the long PUA strings a full screen produces (several hundred chars) without truncation | 3 (rig) | `PlayerHud` splits across slots if needed |
| V11 | A real 26.3 client accepts the generated pack (fonts, items/cursor_hand.json, boss bar sprite overrides) and renders a screen pixel-exactly | rig run pending | pack builder output |
| V12 | A `ClientboundPlayerPositionPacket` with relative X/Y/Z/DELTA flags and absolute rotation, sent to a passenger, snaps the view without dismounting or moving the client | rig run pending | `RecenterLock` (fallback: `sendRotation` without handshake) |
| V13 | Attack / use-item clicks reach the server while the camera is pinned to another entity | 7 (rig / Cursor Lab) | `CameraPinLock` |
| V14 | Marker armor stand seat: the client renders the rider at a stable eye height and sends `Rot` packets every tick | rig run pending | `Stands` |
