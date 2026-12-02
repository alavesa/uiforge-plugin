# ADR 0001: Module layout and the no-shading dependency policy

## Context
The plugin needs YAML and JSON parsing, a layout engine, a pack builder, packet access, an HTTP/WebSocket server
and a browser app. The brief asks for zero hard plugin dependencies, pure-Java testability of the core and NMS in
one isolated module.

## Decision
Gradle (Kotlin DSL) multi-module: `core` (pure Java), `nms` (server internals), `web-server` (Netty HTTP/WS),
`plugin` (Paper glue, produces the jar), `web-editor` (npm/Vite, built separately, copied into the jar).
Third-party libraries are **never shaded**. We use exactly what Paper 26.3 already puts on the classpath:
gson 2.14.0, snakeyaml 2.2, netty 4.2.16.Final (verified in `libraries/`). They are `compileOnly` with the same
versions pinned in `gradle/libs.versions.toml`. `core` may use gson and snakeyaml because both are plain Java
with no Bukkit types; it may not use anything else.

## Consequences
- The plugin jar contains only our classes; no relocation, no classpath conflicts with other plugins.
- `./gradlew build` works offline once the Gradle cache is warm; no `MavenLibraryResolver` downloads at server start.
- If a future Paper build drops or upgrades one of these libraries, the pinned version in the catalog is the single
  place to update, and `NmsAccess.probe()` plus startup self-checks report the mismatch instead of failing later.
- `core` tests run on a plain JVM in milliseconds.
