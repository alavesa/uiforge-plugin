# Web editor protocol (v1)

Transport: HTTP + JSON for documents and files, one WebSocket (`/ws`) for live sync. Every message is a JSON object
with a `type`. The protocol version is announced in `GET /api/session` (`protocol`) and in `hello`/`welcome`; a
client with another version is closed with code 4002.

## Authentication

1. In game: `/uiforge web` issues a one-time token (32 random bytes, base64url, TTL `web-server.token-ttl-seconds`,
   bound to the player and their permission scopes) and prints `<public-url>/login?token=...`.
2. `GET /login?token=...` redeems it (constant-time digest compare, single use) and sets the `uiforge_session` cookie
   (HttpOnly, SameSite=Strict, Secure when the public URL is https), then redirects to `/`.
3. `GET /api/session` returns `{player, uuid, scopes, csrf, schema, protocol, plugin}`. The `csrf` value must be sent
   as `X-UIForge-CSRF` on every POST/PUT/DELETE; those requests must also come from the same origin.
4. Sessions expire after `web-server.session-ttl-minutes` of inactivity. `POST /logout` ends one.

Scopes come from permissions: `edit` + `preview` (`uiforge.edit`), `create` (`uiforge.edit.create`), `delete`
(`uiforge.edit.delete`), `actions` (`uiforge.edit.actions`), `images` (`uiforge.web.images`), `admin` (everything).

## HTTP

| Method, path | Scope | Purpose |
|--------------|-------|---------|
| `GET /` and bundle paths | session | the editor (served from the jar) |
| `GET /api/session` | session | who am I, CSRF token, versions |
| `GET /api/schema` | session | `schema/uiforge.schema.json` |
| `GET /api/project` | session | snapshot: screens and HUDs with revisions, images, lang, settings, problems, locks |
| `GET /api/players` | session | online players and their pack state (for preview) |
| `GET /api/screens/<id>`, `GET /api/huds/<id>` | session | one document |
| `PUT /api/screens/<id>`, `PUT /api/huds/<id>` | edit (+actions when actions change) | validate, lock, write atomically, bump revision, broadcast `changed`; 422 with `errors` when invalid, 423 when locked by someone else |
| `DELETE /api/screens/<id>`, `DELETE /api/huds/<id>` | delete | remove (backups kept), broadcast `removed` |
| `GET /api/images/<key>.png` | session | texture bytes |
| `POST /api/images` `{key, png: base64, frames?}` | images | PNG magic/IHDR/APNG validation, size cap `max-upload-kb`, per-session upload limit |
| `DELETE /api/images/<key>[?force=true]` | images | 409 with `used-by` when referenced unless forced |
| `GET /api/locks` | session | document locks (in-game and web) |
| `POST /api/preview` `{player, kind, document}` | preview | show an unsaved document to a player; 409 with the reason on failure |
| `DELETE /api/preview?player=` | preview | stop the preview |
| `GET /api/export.zip` | session | project export: YAML tree, images, built pack, README |
| `GET /api/pack.zip` | session | current resource pack |
| `GET /pack/<sha1>.zip` | none | resource pack download for game clients |

Errors are `{error: code, message}`. Rate limits: `requests-per-minute` per address (429), `uploads-per-minute`
per session.

## WebSocket `/ws`

Upgrade requires the session cookie and an `Origin` header equal to the public URL's origin (or `http(s)://<Host>`
without a public URL). Messages per connection are limited to 1200 per minute; frames to `max-request-kb`.

Document keys are `screen:<id>` and `hud:<id>`. Each document has a server **revision** (starts at 1, increments on
every write from any editor and on every project reload that changed the file).

### Client to server

| type | fields | effect |
|------|--------|--------|
| `hello` | `protocol: 1`, `since: {docKey: revision}` | required first; answered with `welcome`; documents newer than `since` are re-sent as `changed` (reconnect resync) |
| `ping` | `t` | `pong {t}` |
| `select` | `kind, id, element|null` | selects (locks) an element for this connection; others get `selection`; a taken element answers `selection-denied {by}` |
| `update` | `kind, id, element, revision, patch` | replaces one element with `patch` (full element object). Refused with `conflict` when another connection has it selected. If `revision` is older than the server's and the element differs, the patch still applies (last writer wins) and a `conflict` tells the client to refresh |
| `doc` | `kind, id, revision, document` | replaces the whole document (add/delete/reorder/settings). Refused with `conflict` when `revision` is stale |
| `lock` / `unlock` | `kind, id` | document lock shared with the in-game editor; `lock-denied {by}` when held |
| `preview` | `player, kind, document` | push to a player; followed by `preview-status` updates once a second |
| `preview-stop` | | stop the preview this connection started |

### Server to client

| type | fields |
|------|--------|
| `welcome` | `protocol, connection, player, scopes, project, locks` |
| `changed` | `kind, id, revision, by, document` (any save by anyone, including the in-game editor and `/uiforge reload`) |
| `removed` | `kind, id, by` |
| `selection` | `kind, id, element, connection, by` |
| `selection-denied` | `kind, id, element, by` |
| `conflict` | `kind, id, element?, yourRevision, serverRevision, message` |
| `locks` | `locks: {docKey: holderDisplay}` |
| `lock-denied` | `kind, id, by` |
| `images` | `images` (registry changed) |
| `preview-status` | `player, state: PACK_BUILDING|PACK_DOWNLOADING|READY|FAILED|NONE, message` |
| `error` | `error, message, errors?` |
| `pong` | `t` |

### Conflict model

Per-element last-writer-wins with element locks while selected: two editors cannot select the same element, and an
`update` on an element someone else has selected is refused. Whole-document operations require the current revision
(optimistic concurrency). All writes are validated against the schema before they touch disk; the in-memory project
reloads from disk after every write, so game clients and every WebSocket see the same bytes.

### Queues

Incoming frames are bounded by the aggregator (`max-request-kb`) and the per-connection message rate; outgoing
messages are written through Netty's channel buffer and a connection that cannot keep up is closed by the server's
read timeout (60 s without traffic; clients ping every 20 s).
