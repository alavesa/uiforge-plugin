# ADR 0011: Pack hosting and delivery

## Context
Players must receive a pack that changes as designers edit, without reconnecting, without a separate web host.

## Decision
The embedded web server (ADR 0003) serves `GET /pack/<sha1>.zip` from memory. Delivery uses Adventure's
`sendResourcePacks` with a **stable pack UUID** derived from the plugin name, so each push replaces the previous
version in the client's list instead of stacking. Rebuilds are debounced (`pack.rebuild-debounce-ticks`), built
off-thread, deterministic (sorted entries, zero timestamps) so an unchanged project yields the same SHA-1 and no
re-push. Per-player status (`PlayerResourcePackStatusEvent` by UUID) gates rendering: screens open only once
`SUCCESSFULLY_LOADED`; `DECLINED`/`FAILED_*` show a plain-text fallback message and never render glyph UIs.
`pack.public-url` overrides the URL for reverse proxies. The same-port trick used in other plugins on this
machine is deliberately not used: a second HTTP responder on the Minecraft port has caused cross-plugin 404s.

## Consequences
- Hot reload in one round trip; unchanged content never re-downloads.
- One failed download can make a 26.3 client drop other server packs, so the server never pushes a URL it has not
  verified itself (it fetches its own `public-url` once after start and logs a warning if that fails).
