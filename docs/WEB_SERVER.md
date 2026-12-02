# Web server

The plugin embeds an HTTP + WebSocket server (Netty, shipped with Paper; ADR 0003). It serves the resource pack to
game clients and the editor to browsers.

## Defaults and exposure

- Binds `127.0.0.1:8085`. Only the machine running the server can reach it. For a remote browser, either SSH port
  forwarding (`ssh -L 8085:127.0.0.1:8085 host`) or a reverse proxy.
- `web-server.allow-remote-bind: true` is required for any other bind address; the log then prints a loud warning.
  **Do not expose the port directly to the internet.** Put TLS in front:

```nginx
server {
    listen 443 ssl;
    server_name ui.example.org;
    # certificates ...
    location / {
        proxy_pass http://127.0.0.1:8085;
        proxy_http_version 1.1;
        proxy_set_header Upgrade $http_upgrade;
        proxy_set_header Connection "upgrade";
        proxy_set_header Host $host;
        proxy_set_header X-Forwarded-For $remote_addr;
        client_max_body_size 4m;
    }
}
```

Then set `web-server.public-url: https://ui.example.org` (used for links, cookies' `Secure` flag and the Origin
check) and `pack.public-url` to the same host if game clients should download the pack through the proxy.

## Security model

| Threat | Measure |
|--------|---------|
| guessing the editor URL | one-time login tokens from `/uiforge web`: 256-bit random, single use, short TTL, constant-time compare, bound to the player and scopes |
| stolen cookie replay | HttpOnly, SameSite=Strict, Secure on https; idle expiry; `/logout` |
| CSRF | SameSite=Strict cookie plus `X-UIForge-CSRF` double submit on every mutating request plus Origin / `Sec-Fetch-Site` check |
| WebSocket hijack from another site | upgrade requires the cookie and an `Origin` equal to the public URL (or the Host) |
| brute force / flooding | per-address request limit, per-session upload limit, per-connection message limit, 64 KiB request cap by default, 60 s read timeout |
| malicious uploads | PNG signature, IHDR bounds (≤ 4096², 8-bit), no APNG/interlace, size cap; files written under `images/` with validated keys only |
| path traversal | ids and image keys are `^[a-z][a-z0-9_]{0,63}$`; static files are served only from the jar bundle, never from disk |
| zip-slip | the server never extracts archives; export is generated, import happens by copying files |
| privilege escalation via commands | editing actions needs `uiforge.edit.actions`; `run-as-console` additionally needs `actions.allow-run-as-console` and `uiforge.admin` at click time |
| clickjacking / sniffing | `X-Frame-Options: DENY`, `X-Content-Type-Options: nosniff`, strict CSP (no remote origins), `Referrer-Policy: no-referrer` |
| accountability | `logs/web-audit.log`: logins, failed logins, bad origins, saves, deletes, uploads, previews, exports |

The web threads never call Bukkit directly: requests that need the game hop to the main thread and wait at most two
seconds. File writes are atomic (temp file + fsync + rename) with backup rotation.
