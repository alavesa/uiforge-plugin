# ADR 0012: Persistence: atomic writes, SnakeYAML, backups

## Context
Screens, HUDs, locks, player snapshots and the glyph lock are all YAML that both humans and two editors modify.
A crash mid-write must never leave a truncated file, and a session snapshot must be on disk before cursor mode
begins.

## Decision
All writes go through `AtomicFiles.write(path, bytes)`: write to `path.tmp` in the same directory, `fsync`, then
`Files.move(ATOMIC_MOVE, REPLACE_EXISTING)`. Editors keep `n` rotating backups (`config.editor.backups`) in
`.backups/`. YAML is emitted by SnakeYAML with a fixed, sorted key order per schema section so diffs are small and
comments authored by hand are preserved by a comment-carrying round trip for the top-level keys we know
(unknown comments are kept as a leading block). Player snapshots are written synchronously (small files) on the
async path and the session starts only after the write future completes.

## Consequences
- No partial files, ever; `fsync` cost is negligible at these sizes.
- Comment preservation is best-effort inside nested maps; the documentation says where comments survive.
