# ADR 0003: Embedded web server on Paper's bundled Netty

## Context
The web editor needs HTTP (static bundle, REST, pack download) and WebSocket (live sync). Candidates:
the JDK's `com.sun.net.httpserver.HttpServer` (no server-side WebSocket), a library via `MavenLibraryResolver`
(Javalin/Jetty/Undertow: downloads at boot, large), or Netty, which Paper already ships with `netty-codec-http`
(verified: `HttpServerCodec`, `HttpObjectAggregator`, `WebSocketServerProtocolHandler`, `CorsHandler` in 4.2.16.Final).

## Decision
Netty from the server classpath, in its own `NioEventLoopGroup` (1 boss + 2 workers) separate from Minecraft's
network threads, bound to `127.0.0.1:8085` by default. Request handling never touches Bukkit directly: handlers
post work to the plugin's main-thread scheduler and get futures back. Static files are served from the jar with
precomputed ETags; the pack is served from the builder's in-memory byte array with its SHA-1 as ETag.

## Consequences
- Zero downloads, one process, one port for editor + pack.
- Netty's HTTP stack is low level; routing, sessions, CSRF, rate limiting and size limits are ours (Phase 5),
  which is also where the security requirements of the brief are implemented explicitly rather than inherited.
- Remote binding is opt-in with a loud warning; TLS is delegated to a reverse proxy (documented in Phase 5).
