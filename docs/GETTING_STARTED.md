# Getting started

## Build

```sh
./gradlew build                                   # all Java modules + tests → plugin/build/libs/UIForge-<version>.jar
cd web-editor && npm install && npm run build && npm test && cd ..   # editor bundle (dist/), then
./gradlew :plugin:jar                             # ...embeds dist/ into the jar under web/
./gradlew runServer                               # optional: downloads Paper 26.3 into run/ and starts it with the jar
```

Requirements: JDK 25+ (the build targets `--release 25`), Node 20+, Gradle via the wrapper. No Maven downloads
happen at server start; gson, snakeyaml and netty come from Paper itself.

## Install

1. Copy the jar into `plugins/`. Delete any older `UIForge-*.jar` first (Paper loads the first same-named jar).
2. Start the server. First start writes the example project into `plugins/UIForge/` (two screens, one HUD,
   images, lang) and builds the pack. The log shows `pack built: … sha1 …` and `web server listening on 127.0.0.1:8085`.
3. Join, accept the resource pack, run `/uiforge open main_menu`. Move the mouse: the cursor moves, the camera does
   not. Hover and click the buttons; F closes.
4. Run `/uiforge calibrate` once per player who should see edge-anchored elements at exact positions.

## Edit

- In game: `/uiforge edit main_menu` (docs/EDITOR.md).
- In a browser: `/uiforge web` prints a one-time link. The server listens on loopback only; open the link on the
  machine running the server, use an SSH tunnel, or set up the reverse proxy from docs/WEB_SERVER.md.

## Files

```
plugins/UIForge/
  config.yml  images.yml  cursor.yml  glyphs.lock.yml
  screens/*.yml  huds/*.yml  lang/*.yml  images/*.png
  players/<uuid>.yml   logs/web-audit.log
```
`glyphs.lock.yml` is generated and append-only; keep it with the project. docs/YAML_MODEL.md documents every key.

## Commands and permissions

See README.md (commands) and `plugin/src/main/resources/paper-plugin.yml` (permission tree; `uiforge.admin`
grants everything, `uiforge.use` is default-true).

## When something looks wrong

| Symptom | Check |
|---------|-------|
| menu text shows boxes / nothing | the player's pack state: `/uiforge pack status`; `pack.public-url` must be reachable from the client |
| everything from several plugins broke for one player | one failed pack download drops other server packs on 26.3: look for `FAILED` in `/uiforge pack status` |
| cursor does not move | `/uiforge info` → "server internals: MISSING" means the packet layer did not bind; the player gets SLOT_GRID |
| edge-anchored elements are off | `/uiforge calibrate` for that player |
| editor says locked | another editor holds the document; locks expire after `editor.lock-timeout-minutes` |
| a player is stuck | `/uiforge failsafe <player>` restores their state; it also runs automatically on their next join |
