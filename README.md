# UIForge

Custom GUIs and HUDs for **Paper 26.3 / Java 25** defined in YAML and drawn through a generated resource pack
(font glyphs + negative-space spacing), a **head-movement cursor** that needs no client mod, an in-game editor
built on Paper Dialogs, and a built-in web editor with live sync. No client mods, no hard plugin dependencies,
nothing shaded.

> Version 1.0.0. Boot-tested on Paper 26.3 at every phase; the client-side behaviours that need a real 26.3
> client are listed as `VERIFY(26.3)` in `docs/VERSION_NOTES.md` and in `docs/KNOWN_LIMITATIONS.md`.
> See `docs/VERSION_NOTES.md` for what is verified against the 26.3 artifacts and what is still `VERIFY(26.3)`.

## Layout

```
core/         pure Java: schema model, layout, glyph allocator, space decomposer, pack builder, diff engine
nms/          the only module touching server internals (MethodHandles on Mojang-mapped names)
web-server/   embedded HTTP + WebSocket server on Paper's bundled Netty
plugin/       Paper plugin (commands, listeners, Dialog editor, cursor engine, runtime, persistence)
web-editor/   Vite + TypeScript visual editor, bundled into the jar
schema/       uiforge.schema.json: the single source of truth, plus shared validator test vectors
examples/     complete annotated example project
docs/         VERSION_NOTES, YAML_MODEL, ADRs
tools/        helper scripts (example image generator)
```

## Build

```sh
cd web-editor && npm install && npm run build && npm test && cd ..   # editor bundle (dist/) + web tests
./gradlew build                                                        # all Java modules + tests, bundle embedded
./gradlew release                                                      # build/release/UIForge-<version>.jar + .sha256
cd web-editor && npm run e2e                                           # Playwright smoke test (needs: npx playwright install chromium)
```

Requirements: JDK 25 or newer (the build targets `--release 25`), Node 20+ for the editor. Gradle comes from the
wrapper.

```sh
./gradlew runServer                # downloads Paper 26.3 into run/, installs the jar, starts the server (console attached)
```

On first start the plugin installs the example project into `plugins/UIForge/`, builds the pack and serves it on
`http://127.0.0.1:8085/pack/<sha1>.zip`. Connect a client to `localhost`, accept the pack, run `/uiforge open main_menu`.

## Commands

| Command | Permission | Purpose |
|---------|------------|---------|
| `/uiforge open <screen> [player]` | `uiforge.use` (`.admin` for others) | open a screen |
| `/uiforge close [player]` | `uiforge.use` | close the open screen |
| `/uiforge list` | `uiforge.use` | list screens and HUD layers |
| `/uiforge reload` | `uiforge.reload` | reload files, rebuild and re-send the pack |
| `/uiforge pack [status|rebuild|send]` | `uiforge.admin` | pack status per player, force a rebuild |
| `/uiforge info` | `uiforge.admin` | version, internals probe, web server state |
| `/uiforge calibrate` | `uiforge.calibrate` | measure your screen so edge anchors are exact |
| `/uiforge cursor <mode|renderer|sensitivity|reset> [value]` | `uiforge.use` | personal cursor settings |
| `/uiforge lab [seconds]` | `uiforge.lab` | measure the camera strategies and print a report |
| `/uiforge failsafe <player|all>` | `uiforge.failsafe` | force players out of cursor mode and restore them |
| `/uiforge edit <id>` / `edit new <screen|hud> <id>` | `uiforge.edit` | in-game editor (docs/EDITOR.md) |
| `/uiforge web` | `uiforge.web` | one-time, expiring web editor link (docs/WEB_SERVER.md) |

## Public API

`UIForgeApi.get()` (Bukkit services): open/close screens, register `{var:...}` providers, contribute files to the
generated pack (`PackContribution`), reload. See `plugin/src/main/java/dev/uiforge/plugin/api/UIForgeApi.java`.

## Renaming

Change `uiforge.name` in `gradle.properties` and `NAME` in `core/src/main/java/dev/uiforge/core/Brand.java`.

## Documents

- `docs/VERSION_NOTES.md`: every 26.3 API, packet, pack and text-component fact this project relies on, with its verification status.
- `docs/YAML_MODEL.md`: files, coordinates, elements, actions, the expression language, HUD carriers.
- `docs/CURSOR.md`: camera strategies, input mapping, rendering, safety, calibration, the Cursor Lab.
- `docs/EDITOR.md`: in-game editor controls, property panel, action syntax, autosave, locks, permissions.
- `docs/WEB_SERVER.md`: exposure, reverse proxy, the security model.
- `docs/PROTOCOL.md`: HTTP endpoints and the WebSocket live-sync protocol.
- `docs/WEB_EDITOR.md`: the browser editor, connected vs standalone mode, export paths.
- `docs/GETTING_STARTED.md`: build, install, first menu, troubleshooting.
- `docs/KNOWN_LIMITATIONS.md`: what a vanilla client cannot do and how each limitation is mitigated.
- `docs/TEST_MATRIX.md`: what is tested where, and what is not.
- `CHANGELOG.md`.
- `docs/adr/`: decisions and their trade-offs.
- `examples/project/`: a loadable example with comments on every key.
