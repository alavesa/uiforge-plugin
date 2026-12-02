# Test matrix

| Area | Where | What | Status |
|------|-------|------|--------|
| Schema | core `SchemaVectorsTest`, web `tests/schema.test.ts` | 7 shared vectors + 9 example files validate identically in Java and Ajv; schema stays inside the keyword subset | automated, green |
| Validator | core `JsonSchemaValidatorTest` | every supported keyword, $ref forms, errors with paths | automated |
| Migrations | core `MigrationsTest` | chaining, rejection of newer versions, immutability | automated |
| Model | core `ModelParserTest` | example project parsing, semantic checker, duplicate ids, animation math, colours | automated |
| Layout | core `LayoutEngineTest`, `HitTesterTest`, `ViewportAndGeometryTest`, `LayoutVectorsTest`; web `tests/layout.test.ts` | anchors, exactness flags, groups, text alignment, z order, hit testing, calculateScale replica; 570 shared placements identical in Java and TypeScript | automated |
| Glyph engine | core `SpaceDecomposerTest` (exhaustive −8191..8191), `GlyphAllocatorTest`, `GlyphLayoutTest`; web `tests/glyphs.test.ts` | minimal decomposition, lock round trip, ascent solving, tiling, zero net advance, carrier scale, ASCII fallback | automated |
| Pack | core `PngAndCodecTest`, `PackBuilderTest`; plugin `PackServiceTest` | PNG rejection cases, ImageIO colour types, determinism across builds and lock reloads, limits, merge-API collisions, HTTP route | automated |
| Smoothing | core `SmoothingTest` | 1€ convergence and jitter attenuation, spring no-overshoot and stability, extrapolator clamp | automated |
| IO | core `AtomicFilesTest`, `YamlToJsonTest` | atomic writes, backup rotation, YAML round trips, duplicate keys/tags rejected | automated |
| Cursor | plugin `CursorMathTest`, `PlayerSinkTest`, `CursorSettingsAndGridTest` | yaw wrap, scroll wrap, correction handshake exactness, sneak strip, foreign boss bar counting, slot grid mapping | automated |
| Editor | plugin `EditorDocumentTest`, `ActionSyntaxAndLocksTest` | validated mutations with rollback, undo/redo bounds, action syntax round trip, lock semantics, overlay | automated |
| Web server | web-server `WebServerTest`, `SecurityPrimitivesTest` | routes, headers, 404/405/413, remote-bind refusal, tokens single-use/expiry, sessions, CSRF, rate limiter, origin checks | automated |
| Plugin config | plugin `PluginConfigTest`, `CarrierResolutionTest` | defaults, example config, pack URL precedence, AUTO carrier resolution | automated |
| Server boot | manual (scratchpad Paper 26.3 server, `./gradlew runServer`) | plugin enables, internals probe resolves, defaults installed, pack built and served (curl 200 + matching SHA-1), commands answer, API auth paths (401/403/404), audit log written, 0 exceptions | done 2026-12-01 for every phase |
| Web editor e2e | `npm run e2e` (Playwright, Chromium) | standalone mode: create document, add element, undo/redo, export download | automated, green 2026-12-01 |
| Performance | core `PerformanceBenchmarkTest` | 50 simulated cursor sessions, filter + layout + glyph render per tick: 1.35 ms per tick total, 0.027 ms per session on this machine (target 0.3 ms); asserted under 1 ms per session | automated |
| Real client | client rig (docs/VERSION_NOTES.md VERIFY list) | pack acceptance, glyph placement, cursor stillness, clicks under camera pin, boss bar sprite override | **not run**: see VERSION_NOTES V2, V4, V9, V11–V14 |
