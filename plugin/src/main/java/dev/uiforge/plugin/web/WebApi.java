package dev.uiforge.plugin.web;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.uiforge.core.Brand;
import dev.uiforge.core.model.Frames;
import dev.uiforge.core.model.ImageEntry;
import dev.uiforge.core.model.ModelParser;
import dev.uiforge.core.pack.PngInspector;
import dev.uiforge.core.schema.ProjectLayout;
import dev.uiforge.core.schema.UiForgeSchema;
import dev.uiforge.core.schema.ValidationError;
import dev.uiforge.plugin.UIForgePlugin;
import dev.uiforge.plugin.config.PluginConfig;
import dev.uiforge.plugin.editor.EditLocks;
import dev.uiforge.plugin.project.Project;
import dev.uiforge.web.HttpRequest;
import dev.uiforge.web.HttpResponse;
import dev.uiforge.web.HttpRoute;
import dev.uiforge.web.JsonUtil;
import dev.uiforge.web.Origins;
import dev.uiforge.web.RateLimiter;
import dev.uiforge.web.TokenService;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

/**
 * REST side of the web editor (docs/PROTOCOL.md, "HTTP"). Runs on web threads; anything touching Bukkit hops to the
 * main thread and waits (bounded). Every state-changing request needs a session cookie, a matching CSRF header and a
 * same-origin Origin; every request is rate limited per address; uploads additionally per session.
 */
public final class WebApi implements HttpRoute {

    public static final String SCOPE_EDIT = "edit";
    public static final String SCOPE_IMAGES = "images";
    public static final String SCOPE_PREVIEW = "preview";
    public static final String SCOPE_DELETE = "delete";
    public static final String SCOPE_ACTIONS = "actions";

    private final UIForgePlugin plugin;
    private final TokenService tokens;
    private final RateLimiter requests;
    private final RateLimiter uploads;
    private final WebAuditLog audit;
    private final EditorSocket socket;
    private final PreviewService preview;
    private final Supplier<PluginConfig> config;

    public WebApi(UIForgePlugin plugin, TokenService tokens, RateLimiter requests, RateLimiter uploads, WebAuditLog audit,
                  EditorSocket socket, PreviewService preview, Supplier<PluginConfig> config) {
        this.plugin = plugin;
        this.tokens = tokens;
        this.requests = requests;
        this.uploads = uploads;
        this.audit = audit;
        this.socket = socket;
        this.preview = preview;
        this.config = config;
    }

    private String remote(HttpRequest r) {
        return r.remote() == null ? "?" : r.remote().getAddress().getHostAddress();
    }

    @Override
    public Optional<HttpResponse> handle(HttpRequest request) {
        String path = request.path();
        if (!path.startsWith("/api/") && !path.equals("/login") && !path.equals("/logout")) {
            return Optional.empty();
        }
        if (!requests.tryAcquire(remote(request))) {
            return Optional.of(JsonUtil.fail(429, "rate_limited", "too many requests"));
        }
        if (path.equals("/login")) {
            return Optional.of(login(request));
        }
        Optional<TokenService.Session> sessionOpt = request.cookie(TokenService.COOKIE).flatMap(tokens::session);
        if (sessionOpt.isEmpty()) {
            audit.record("unauthenticated", remote(request), request.method() + " " + path);
            return Optional.of(JsonUtil.fail(401, "unauthenticated", "no session; use /uiforge web in game for a link"));
        }
        TokenService.Session session = sessionOpt.get();
        boolean mutating = !request.method().equals("GET") && !request.method().equals("HEAD");
        if (mutating) {
            if (!Origins.sameOrigin(request, config.get().web().settings().publicUrl())) {
                audit.record("bad_origin", session.playerName(), request.method() + " " + path + " origin=" + request.header("origin").orElse("-"));
                return Optional.of(JsonUtil.fail(403, "bad_origin", "cross-origin request refused"));
            }
            if (!tokens.csrfValid(session, request.header(TokenService.CSRF_HEADER).orElse(null))) {
                audit.record("bad_csrf", session.playerName(), request.method() + " " + path);
                return Optional.of(JsonUtil.fail(403, "bad_csrf", "missing or wrong CSRF token"));
            }
        }
        try {
            return Optional.of(route(request, session));
        } catch (RuntimeException e) {
            plugin.getLogger().warning("web api failure " + request.method() + " " + path + ": " + e);
            return Optional.of(JsonUtil.fail(500, "internal", "internal error"));
        }
    }

    private HttpResponse login(HttpRequest request) {
        Optional<String> token = request.query("token");
        Optional<TokenService.Session> session = token.flatMap(tokens::redeem);
        if (session.isEmpty()) {
            audit.record("login_failed", remote(request), "token invalid or expired");
            return HttpResponse.html(401, "<!doctype html><title>UIForge</title><h1>Link expired</h1><p>Run <code>/uiforge web</code> in game for a new one.</p>")
                    .header("Content-Security-Policy", "default-src 'none'");
        }
        boolean secure = config.get().web().settings().effectivePublicUrl().startsWith("https://");
        audit.record("login", session.get().playerName(), "from " + remote(request));
        return HttpResponse.empty(303).header("Location", "./").header("Set-Cookie", TokenService.cookie(session.get(), secure));
    }

    private HttpResponse route(HttpRequest request, TokenService.Session session) {
        String path = request.path();
        String method = request.method();
        if (path.equals("/logout") && method.equals("POST")) {
            tokens.revoke(session.id());
            socket.closeSession(session.id());
            audit.record("logout", session.playerName(), "");
            return HttpResponse.empty(204).header("Set-Cookie", TokenService.clearCookie());
        }
        if (path.equals("/api/session") && method.equals("GET")) {
            JsonObject o = new JsonObject();
            o.addProperty("player", session.playerName());
            o.addProperty("uuid", session.player().toString());
            JsonArray scopes = new JsonArray();
            session.scopes().forEach(scopes::add);
            o.add("scopes", scopes);
            o.addProperty("csrf", session.csrf());
            o.addProperty("schema", UiForgeSchema.version());
            o.addProperty("protocol", EditorSocket.PROTOCOL_VERSION);
            o.addProperty("plugin", Brand.NAME + " " + plugin.getPluginMeta().getVersion());
            return JsonUtil.json(200, o);
        }
        if (path.equals("/api/schema") && method.equals("GET")) {
            return JsonUtil.json(200, UiForgeSchema.schema()).header("Cache-Control", "public, max-age=3600");
        }
        if (path.equals("/api/project") && method.equals("GET")) {
            return JsonUtil.json(200, socket.projectSnapshot());
        }
        if (path.equals("/api/export.zip") && method.equals("GET")) {
            try {
                byte[] zip = ProjectExport.build(plugin.projectStore().dataDir(), plugin.packs().current());
                audit.record("export", session.playerName(), zip.length + " bytes");
                return HttpResponse.of(200, zip, "application/zip").header("Content-Disposition", "attachment; filename=\"" + Brand.ID + "-project.zip\"");
            } catch (IOException e) {
                return JsonUtil.fail(500, "export_failed", e.getMessage());
            }
        }
        if (path.equals("/api/pack.zip") && method.equals("GET")) {
            return plugin.packs().current().map(p -> HttpResponse.of(200, p.zip(), "application/zip")
                    .header("Content-Disposition", "attachment; filename=\"" + Brand.ID + "-pack.zip\"")).orElse(JsonUtil.fail(404, "no_pack", "no pack built yet"));
        }
        if (path.startsWith("/api/images/") && method.equals("GET")) {
            String key = path.substring("/api/images/".length()).replace(".png", "");
            return image(key);
        }
        if (path.equals("/api/images") && method.equals("POST")) {
            return uploadImage(request, session);
        }
        if (path.startsWith("/api/images/") && method.equals("DELETE")) {
            return deleteImage(path.substring("/api/images/".length()), request, session);
        }
        for (ProjectLayout kind : new ProjectLayout[] {ProjectLayout.SCREEN, ProjectLayout.HUD}) {
            String prefix = kind == ProjectLayout.SCREEN ? "/api/screens/" : "/api/huds/";
            if (path.startsWith(prefix)) {
                String id = path.substring(prefix.length());
                if (!id.matches("^[a-z][a-z0-9_]{0,63}$")) {
                    return JsonUtil.fail(400, "bad_id", "ids are lower-case letters, digits and underscores");
                }
                return switch (method) {
                    case "GET" -> plugin.projectStore().document(kind, id).map(d -> JsonUtil.json(200, d))
                            .orElse(JsonUtil.fail(404, "not_found", "no such document"));
                    case "PUT" -> saveDocument(kind, id, request, session);
                    case "DELETE" -> deleteDocument(kind, id, session);
                    default -> HttpResponse.methodNotAllowed();
                };
            }
        }
        if (path.equals("/api/players") && method.equals("GET")) {
            return JsonUtil.json(200, onMain(() -> {
                JsonArray arr = new JsonArray();
                for (Player p : Bukkit.getOnlinePlayers()) {
                    JsonObject o = new JsonObject();
                    o.addProperty("name", p.getName());
                    o.addProperty("uuid", p.getUniqueId().toString());
                    o.addProperty("pack", plugin.delivery().state(p.getUniqueId()).state().name());
                    arr.add(o);
                }
                return arr;
            }));
        }
        if (path.equals("/api/preview") && method.equals("POST")) {
            return previewRequest(request, session);
        }
        if (path.equals("/api/preview") && method.equals("DELETE")) {
            String name = request.query("player").orElse("");
            onMain(() -> {
                Player p = Bukkit.getPlayerExact(name);
                if (p != null) {
                    preview.stop(p);
                }
                return null;
            });
            return HttpResponse.empty(204);
        }
        if (path.equals("/api/locks") && method.equals("GET")) {
            JsonObject o = new JsonObject();
            plugin.editLocks().all().forEach((k, v) -> {
                JsonObject l = new JsonObject();
                l.addProperty("holder", v.holderDisplay());
                l.addProperty("expires", v.expiresAtMillis());
                o.add(k, l);
            });
            return JsonUtil.json(200, o);
        }
        return JsonUtil.fail(404, "not_found", "unknown endpoint");
    }

    private HttpResponse image(String key) {
        if (!key.matches("^[a-z][a-z0-9_]{0,63}$")) {
            return HttpResponse.notFound();
        }
        Project p = plugin.project();
        Optional<ImageEntry> entry = p.images().get(key);
        if (entry.isEmpty()) {
            return HttpResponse.notFound();
        }
        try {
            byte[] png = Files.readAllBytes(plugin.projectStore().dataDir().resolve(entry.get().file()));
            return HttpResponse.of(200, png, "image/png").header("Cache-Control", "no-cache");
        } catch (IOException e) {
            return HttpResponse.notFound();
        }
    }

    private HttpResponse uploadImage(HttpRequest request, TokenService.Session session) {
        if (!session.has(SCOPE_IMAGES)) {
            return JsonUtil.fail(403, "forbidden", "missing images scope");
        }
        if (!uploads.tryAcquire(session.id())) {
            return JsonUtil.fail(429, "rate_limited", "too many uploads");
        }
        Optional<JsonObject> body = JsonUtil.parseObject(request.bodyText());
        if (body.isEmpty() || !body.get().has("key") || !body.get().has("png")) {
            return JsonUtil.fail(400, "bad_request", "expected {key, png (base64), frames?: {count, direction}}");
        }
        String key = body.get().get("key").getAsString();
        if (!key.matches("^[a-z][a-z0-9_]{0,63}$")) {
            return JsonUtil.fail(400, "bad_id", "image keys are lower-case letters, digits and underscores");
        }
        byte[] png;
        try {
            png = Base64.getDecoder().decode(body.get().get("png").getAsString());
        } catch (IllegalArgumentException e) {
            return JsonUtil.fail(400, "bad_request", "png is not valid base64");
        }
        long maxBytes = config.get().web().maxUploadKb() * 1024L;
        if (png.length > maxBytes) {
            return JsonUtil.fail(413, "too_large", "upload exceeds " + maxBytes + " bytes");
        }
        try {
            PngInspector.inspect(png);
        } catch (PngInspector.InvalidPngException e) {
            return JsonUtil.fail(400, "bad_png", e.getMessage());
        }
        Frames frames = Frames.SINGLE;
        if (body.get().has("frames") && body.get().get("frames").isJsonObject()) {
            JsonObject f = body.get().getAsJsonObject("frames");
            int count = f.has("count") ? f.get("count").getAsInt() : 1;
            Frames.Direction dir = f.has("direction") && f.get("direction").getAsString().equalsIgnoreCase("horizontal")
                    ? Frames.Direction.HORIZONTAL : Frames.Direction.VERTICAL;
            if (count < 1 || count > 256) {
                return JsonUtil.fail(400, "bad_request", "frames.count must be 1..256");
            }
            frames = new Frames(count, dir);
        }
        try {
            plugin.projectStore().writeImage(key, png, frames, config.get().editor().backups());
        } catch (IOException | RuntimeException e) {
            return JsonUtil.fail(400, "write_failed", e.getMessage());
        }
        audit.record("image_upload", session.playerName(), key + " " + png.length + " bytes");
        reloadOnMain();
        JsonObject out = new JsonObject();
        out.addProperty("key", key);
        return JsonUtil.json(201, out);
    }

    private HttpResponse deleteImage(String key, HttpRequest request, TokenService.Session session) {
        if (!session.has(SCOPE_IMAGES)) {
            return JsonUtil.fail(403, "forbidden", "missing images scope");
        }
        if (!key.matches("^[a-z][a-z0-9_]{0,63}$")) {
            return JsonUtil.fail(400, "bad_id", "bad image key");
        }
        List<String> users = usages(key);
        boolean force = request.query("force").map("true"::equals).orElse(false);
        if (!users.isEmpty() && !force) {
            JsonObject o = JsonUtil.error("in_use", "image is used by " + users);
            JsonArray arr = new JsonArray();
            users.forEach(arr::add);
            o.add("used-by", arr);
            return JsonUtil.json(409, o);
        }
        try {
            if (!plugin.projectStore().deleteImage(key, config.get().editor().backups())) {
                return JsonUtil.fail(404, "not_found", "no such image");
            }
        } catch (IOException e) {
            return JsonUtil.fail(500, "delete_failed", e.getMessage());
        }
        audit.record("image_delete", session.playerName(), key + (force ? " (forced, used by " + users + ")" : ""));
        reloadOnMain();
        return HttpResponse.empty(204);
    }

    /** Documents referencing an image key. */
    List<String> usages(String key) {
        Project p = plugin.project();
        List<String> out = new java.util.ArrayList<>();
        p.screens().values().forEach(s -> {
            boolean used = ModelParser.referencedImages(s.elements()).contains(key)
                    || s.background().flatMap(b -> b.image()).map(key::equals).orElse(false)
                    || s.cursorImage().map(key::equals).orElse(false);
            if (used) {
                out.add("screens/" + s.id());
            }
        });
        p.huds().values().forEach(h -> {
            if (ModelParser.referencedImages(h.elements()).contains(key)) {
                out.add("huds/" + h.id());
            }
        });
        return out;
    }

    private HttpResponse saveDocument(ProjectLayout kind, String id, HttpRequest request, TokenService.Session session) {
        if (!session.has(SCOPE_EDIT)) {
            return JsonUtil.fail(403, "forbidden", "missing edit scope");
        }
        Optional<JsonObject> body = JsonUtil.parseObject(request.bodyText());
        if (body.isEmpty()) {
            return JsonUtil.fail(400, "bad_request", "body must be the document as JSON");
        }
        Optional<EditLocks.Lock> held = plugin.editLocks().tryAcquire(kind, id, "web:" + session.id(), session.playerName() + " (web)",
                config.get().editor().lockTimeoutMinutes() * 60_000L);
        if (held.isPresent()) {
            return JsonUtil.fail(423, "locked", "being edited by " + held.get().holderDisplay());
        }
        if (!session.has(SCOPE_ACTIONS) && EditorSocket.actionsChanged(plugin.projectStore().document(kind, id), body.get())) {
            return JsonUtil.fail(403, "forbidden", "editing actions needs the actions scope");
        }
        try {
            List<ValidationError> errors = plugin.projectStore().write(kind, id, body.get(), config.get().editor().backups());
            if (!errors.isEmpty()) {
                JsonObject o = JsonUtil.error("invalid", errors.get(0).display());
                JsonArray arr = new JsonArray();
                errors.forEach(e -> arr.add(e.display()));
                o.add("errors", arr);
                return JsonUtil.json(422, o);
            }
        } catch (IOException e) {
            return JsonUtil.fail(500, "write_failed", e.getMessage());
        }
        audit.record("save", session.playerName(), kind + " " + id);
        long revision = socket.bump(kind, id, session.id());
        reloadOnMain();
        JsonObject out = new JsonObject();
        out.addProperty("revision", revision);
        return JsonUtil.json(200, out);
    }

    private HttpResponse deleteDocument(ProjectLayout kind, String id, TokenService.Session session) {
        if (!session.has(SCOPE_DELETE)) {
            return JsonUtil.fail(403, "forbidden", "missing delete scope");
        }
        Optional<EditLocks.Lock> held = plugin.editLocks().holder(kind, id);
        if (held.isPresent() && !held.get().holder().equals("web:" + session.id())) {
            return JsonUtil.fail(423, "locked", "being edited by " + held.get().holderDisplay());
        }
        try {
            if (!plugin.projectStore().deleteFile(kind, id, config.get().editor().backups())) {
                return JsonUtil.fail(404, "not_found", "no such document");
            }
        } catch (IOException e) {
            return JsonUtil.fail(500, "delete_failed", e.getMessage());
        }
        audit.record("delete", session.playerName(), kind + " " + id);
        socket.removed(kind, id, session.id());
        reloadOnMain();
        return HttpResponse.empty(204);
    }

    private HttpResponse previewRequest(HttpRequest request, TokenService.Session session) {
        if (!session.has(SCOPE_PREVIEW)) {
            return JsonUtil.fail(403, "forbidden", "missing preview scope");
        }
        Optional<JsonObject> body = JsonUtil.parseObject(request.bodyText());
        if (body.isEmpty() || !body.get().has("player") || !body.get().has("kind") || !body.get().has("document")) {
            return JsonUtil.fail(400, "bad_request", "expected {player, kind: screen|hud, document}");
        }
        String name = body.get().get("player").getAsString();
        ProjectLayout kind = body.get().get("kind").getAsString().equals("hud") ? ProjectLayout.HUD : ProjectLayout.SCREEN;
        JsonObject doc = body.get().getAsJsonObject("document");
        String result = onMain(() -> {
            Player p = Bukkit.getPlayerExact(name);
            if (p == null) {
                return "player not online";
            }
            return preview.push(p, kind, doc).orElse("");
        });
        audit.record("preview", session.playerName(), kind + " -> " + name + (result.isEmpty() ? "" : " FAILED " + result));
        if (!result.isEmpty()) {
            return JsonUtil.fail(409, "preview_failed", result);
        }
        JsonObject out = new JsonObject();
        out.addProperty("status", "pushed");
        return JsonUtil.json(200, out);
    }

    private void reloadOnMain() {
        plugin.scheduler().runMain(plugin::reloadProject);
    }

    /** Runs on the main thread and waits up to two seconds. */
    <T> T onMain(Supplier<T> task) {
        if (plugin.scheduler().isMainThread()) {
            return task.get();
        }
        CompletableFuture<T> future = new CompletableFuture<>();
        plugin.scheduler().runMain(() -> {
            try {
                future.complete(task.get());
            } catch (RuntimeException e) {
                future.completeExceptionally(e);
            }
        });
        try {
            return future.get(2, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted");
        } catch (ExecutionException e) {
            throw new IllegalStateException(e.getCause());
        } catch (TimeoutException e) {
            throw new IllegalStateException("server busy");
        }
    }

    static Map<String, Object> noop() {
        return Map.of();
    }

    static UUID uuid(String s) {
        return UUID.fromString(s);
    }
}
