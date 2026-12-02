# ADR 0004: One JSON Schema, a subset validator in Java, Ajv in the browser

## Context
YAML on the server and JSON in the browser must obey the same rules. Full JSON Schema validators for Java pull
in Jackson or org.json and would have to be shaded or downloaded (ADR 0001 forbids both).

## Decision
`schema/uiforge.schema.json` (draft 2020-12) is the single source of truth, packaged into the core jar and
imported by the web editor at build time. The schema restricts itself to a documented keyword subset (listed in
its `description`). `core/.../schema/SchemaValidator` implements exactly that subset over gson's `JsonElement`
(YAML is converted SnakeYAML → `JsonElement` first, so one validator serves both). The browser uses Ajv 8 with
`strict: true`. Shared vectors in `schema/test-vectors/*.json` are run by both test suites; a vector that
disagrees fails the build on whichever side is wrong. Types are hand-written on both sides (Java records,
TypeScript interfaces) and checked by the same vectors; generators were judged not worth the toolchain weight.

## Consequences
- No validator dependency in Java; the subset is ~400 lines and fully unit-tested (Phase 1).
- Schema authors must stay in the subset; a schema-lint test fails on any keyword outside it.
- Error messages carry JSON-pointer paths that the plugin maps back to `file#yaml.path` for users.
