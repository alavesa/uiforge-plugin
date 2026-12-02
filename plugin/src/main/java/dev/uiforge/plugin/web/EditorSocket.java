package dev.uiforge.plugin.web;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.uiforge.core.model.ImageEntry;
import dev.uiforge.core.schema.ProjectLayout;
import dev.uiforge.core.schema.ValidationError;
import dev.uiforge.plugin.UIForgePlugin;
import dev.uiforge.plugin.config.PluginConfig;
import dev.uiforge.plugin.editor.EditLocks;
import dev.uiforge.plugin.editor.EditorDocument;
import dev.uiforge.plugin.project.Project;
import dev.uiforge.web.HttpRequest;
import dev.uiforge.web.JsonUtil;
import dev.uiforge.web.Origins;
import dev.uiforge.web.RateLimiter;
import dev.uiforge.web.TokenService;
import dev.uiforge.web.WebSocketEndpoint;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

/**
 * Live-sync protocol v1 over {@code /ws} (docs/PROTOCOL.md). JSON messages with a {@code type}. Documents carry a
 * revision number; element edits are last-writer-wins per element while an element selected by another session is
 * locked for everyone else. Every connection learns about every change (saves from the web, saves from the in-game
 * editor through project reloads, deletions). Reconnects send {@code hello.since} and get what they missed.
 */
public final class EditorSocket implements WebSocketEndpoint {

    public static final int PROTOCOL_VERSION = 1;
    private static final int MAX_MESSAGES_PER_MINUTE = 1200;

    private static final class Client {
        final Connection connection;
        final TokenService.Session session;
        volatile long lastPing = System.currentTimeMillis();
        final java.util.Set<String> selections = ConcurrentHashMap.newKeySet();

        Client(Connection connection, TokenService.Session session) {
            this.connection = connection;
            this.session = session;
        }
    }

    private final UIForgePlugin plugin;
    private final TokenService tokens;
    private final Supplier<PluginConfig> config;
    private final WebAuditLog audit;
    private final PreviewService preview;
    private final Map<String, Client> clients = new ConcurrentHashMap<>();
    private final Map<String, AtomicLong> revisions = new ConcurrentHashMap<>();
    /** (kind:id/element) -> connection id of the session that selected it. */
    private final Map<String, String> elementLocks = new ConcurrentHashMap<>();
    private final RateLimiter messages = new RateLimiter(MAX_MESSAGES_PER_MINUTE);
    private final Map<String, String> previewPlayers = new ConcurrentHashMap<>();

    public EditorSocket(UIForgePlugin plugin, TokenService tokens, Supplier<PluginConfig> config, WebAuditLog audit, PreviewService preview) {
        this.plugin = plugin;
        this.tokens = tokens;
        this.config = config;
        this.audit = audit;
        this.preview = preview;
        plugin.projectStore().onReload(this::onProjectReloaded);
        plugin.scheduler().repeat(this::tick, 20, 20);
    }

    private static String key(ProjectLayout kind, String id) {
        return (kind == ProjectLayout.SCREEN ? "screen" : "hud") + ":" + id;
    }

    public long revision(ProjectLayout kind, String id) {
        return revisions.computeIfAbsent(key(kind, id), k -> new AtomicLong(1)).get();
    }

    /** Increments a document's revision and broadcasts it; returns the new revision. */
    public long bump(ProjectLayout kind, String id, String bySessionId) {
        long rev = revisions.computeIfAbsent(key(kind, id), k -> new AtomicLong(1)).incrementAndGet();
        broadcastChanged(kind, id, rev, bySessionId);
        return rev;
    }

    public void removed(ProjectLayout kind, String id, String bySessionId) {
        revisions.remove(key(kind, id));
        JsonObject msg = new JsonObject();
        msg.addProperty("type", "removed");
        msg.addProperty("kind", kind == ProjectLayout.SCREEN ? "screen" : "hud");
        msg.addProperty("id", id);
        msg.addProperty("by", bySessionId);
        broadcast(msg, null);
    }

    // --- endpoint ------------------------------------------------------------------------------------------------------

    @Override
    public String path() {
        return "/ws";
    }

    @Override
    public Optional<Integer> authorize(HttpRequest upgrade) {
        Optional<TokenService.Session> session = upgrade.cookie(TokenService.COOKIE).flatMap(tokens::session);
        if (session.isEmpty()) {
            return Optional.of(401);
        }
        if (!Origins.sameOrigin(upgrade, config.get().web().settings().publicUrl()) || upgrade.header("origin").isEmpty()) {
            audit.record("ws_bad_origin", session.get().playerName(), upgrade.header("origin").orElse("-"));
            return Optional.of(403);
        }
        return Optional.empty();
    }

    @Override
    public void onOpen(Connection connection, HttpRequest upgrade) {
        Optional<TokenService.Session> session = upgrade.cookie(TokenService.COOKIE).flatMap(tokens::session);
        if (session.isEmpty()) {
            connection.close(4001, "unauthenticated");
            return;
        }
        Client client = new Client(connection, session.get());
        connection.attach(client);
        clients.put(connection.id(), client);
        audit.record("ws_open", session.get().playerName(), connection.id());
    }

    @Override
    public void onText(Connection connection, String text) {
        Client client = (Client) connection.attachment();
        if (client == null) {
            connection.close(4001, "unauthenticated");
            return;
        }
        if (!messages.tryAcquire(connection.id())) {
            error(connection, "rate_limited", "too many messages");
            return;
        }
        Optional<JsonObject> msg = JsonUtil.parseObject(text);
        if (msg.isEmpty() || !msg.get().has("type")) {
            error(connection, "bad_message", "expected a JSON object with a type");
            return;
        }
        try {
            handle(client, msg.get());
        } catch (RuntimeException e) {
            plugin.getLogger().warning("ws message failed: " + e);
            error(connection, "internal", "internal error");
        }
    }

    @Override
    public void onClose(Connection connection) {
        Client client = clients.remove(connection.id());
        if (client != null) {
            releaseSelections(client);
            plugin.editLocks().releaseAll("web:" + client.session.id());
            audit.record("ws_close", client.session.playerName(), connection.id());
            String previewed = previewPlayers.remove(connection.id());
            if (previewed != null) {
                plugin.scheduler().runMain(() -> {
                    Player p = Bukkit.getPlayerExact(previewed);
                    if (p != null) {
                        preview.stop(p);
                    }
                });
            }
        }
    }

    public void closeSession(String sessionId) {
        for (Client c : List.copyOf(clients.values())) {
            if (c.session.id().equals(sessionId)) {
                c.connection.close(4000, "logged out");
            }
        }
    }

    // --- messages --------------------------------------------------------------------------------------------------------

    private void handle(Client client, JsonObject msg) {
        String type = msg.get("type").getAsString();
        switch (type) {
            case "hello" -> hello(client, msg);
            case "ping" -> {
                client.lastPing = System.currentTimeMillis();
                JsonObject pong = new JsonObject();
                pong.addProperty("type", "pong");
                pong.addProperty("t", msg.has("t") ? msg.get("t").getAsLong() : 0);
                send(client, pong);
            }
            case "select" -> select(client, msg);
            case "update" -> update(client, msg);
            case "doc" -> doc(client, msg);
            case "lock", "unlock" -> lock(client, msg, type.equals("lock"));
            case "preview" -> previewMsg(client, msg);
            case "preview-stop" -> {
                String name = previewPlayers.remove(client.connection.id());
                if (name != null) {
                    plugin.scheduler().runMain(() -> {
                        Player p = Bukkit.getPlayerExact(name);
                        if (p != null) {
                            preview.stop(p);
                        }
                    });
                }
            }
            default -> error(client.connection, "unknown_type", "unknown message type " + type);
        }
    }

    private void hello(Client client, JsonObject msg) {
        int protocol = msg.has("protocol") ? msg.get("protocol").getAsInt() : 0;
        if (protocol != PROTOCOL_VERSION) {
            error(client.connection, "protocol", "server speaks protocol " + PROTOCOL_VERSION);
            client.connection.close(4002, "protocol mismatch");
            return;
        }
        JsonObject welcome = new JsonObject();
        welcome.addProperty("type", "welcome");
        welcome.addProperty("protocol", PROTOCOL_VERSION);
        welcome.addProperty("connection", client.connection.id());
        welcome.addProperty("player", client.session.playerName());
        JsonArray scopes = new JsonArray();
        client.session.scopes().forEach(scopes::add);
        welcome.add("scopes", scopes);
        welcome.add("project", projectSnapshot());
        welcome.add("locks", locksJson());
        send(client, welcome);
        // Resync: everything newer than what the client last saw.
        if (msg.has("since") && msg.get("since").isJsonObject()) {
            for (Map.Entry<String, JsonElement> e : msg.getAsJsonObject("since").entrySet()) {
                AtomicLong rev = revisions.get(e.getKey());
                if (rev != null && rev.get() > e.getValue().getAsLong()) {
                    String[] parts = e.getKey().split(":", 2);
                    ProjectLayout kind = parts[0].equals("screen") ? ProjectLayout.SCREEN : ProjectLayout.HUD;
                    changedMessage(kind, parts[1], rev.get(), "resync").ifPresent(m -> send(client, m));
                }
            }
        }
    }

    private void select(Client client, JsonObject msg) {
        String docKey = docKey(msg);
        if (docKey == null) {
            error(client.connection, "bad_message", "select needs kind and id");
            return;
        }
        // Clear this client's previous selections within the document.
        for (String k : List.copyOf(client.selections)) {
            if (k.startsWith(docKey + "/")) {
                elementLocks.remove(k, client.connection.id());
                client.selections.remove(k);
            }
        }
        String element = msg.has("element") && !msg.get("element").isJsonNull() ? msg.get("element").getAsString() : null;
        if (element != null) {
            String k = docKey + "/" + element;
            String holder = elementLocks.putIfAbsent(k, client.connection.id());
            if (holder != null && !holder.equals(client.connection.id())) {
                JsonObject busy = new JsonObject();
                busy.addProperty("type", "selection-denied");
                busy.addProperty("kind", msg.get("kind").getAsString());
                busy.addProperty("id", msg.get("id").getAsString());
                busy.addProperty("element", element);
                busy.addProperty("by", displayOf(holder));
                send(client, busy);
                return;
            }
            client.selections.add(k);
        }
        JsonObject sel = new JsonObject();
        sel.addProperty("type", "selection");
        sel.addProperty("kind", msg.get("kind").getAsString());
        sel.addProperty("id", msg.get("id").getAsString());
        sel.addProperty("element", element);
        sel.addProperty("connection", client.connection.id());
        sel.addProperty("by", client.session.playerName());
        broadcast(sel, client.connection.id());
    }

    private String displayOf(String connectionId) {
        Client c = clients.get(connectionId);
        return c == null ? "another editor" : c.session.playerName();
    }

    private void releaseSelections(Client client) {
        for (String k : client.selections) {
            elementLocks.remove(k, client.connection.id());
        }
        client.selections.clear();
    }

    /** Per-element update: replaces one element in the saved document (last writer wins unless locked by another). */
    private void update(Client client, JsonObject msg) {
        if (!client.session.has(WebApi.SCOPE_EDIT)) {
            error(client.connection, "forbidden", "missing edit scope");
            return;
        }
        String docKey = docKey(msg);
        if (docKey == null || !msg.has("element") || !msg.has("patch") || !msg.get("patch").isJsonObject()) {
            error(client.connection, "bad_message", "update needs kind, id, element, revision, patch");
            return;
        }
        ProjectLayout kind = kindOf(msg);
        String id = msg.get("id").getAsString();
        String element = msg.get("element").getAsString();
        String holder = elementLocks.get(docKey + "/" + element);
        if (holder != null && !holder.equals(client.connection.id())) {
            conflict(client, msg, revision(kind, id), "element selected by " + displayOf(holder));
            return;
        }
        long clientRev = msg.has("revision") ? msg.get("revision").getAsLong() : 0;
        long serverRev = revision(kind, id);
        Optional<JsonObject> current = plugin.projectStore().document(kind, id);
        if (current.isEmpty()) {
            error(client.connection, "not_found", "document does not exist");
            return;
        }
        JsonObject doc = current.get().deepCopy();
        Optional<JsonObject> existing = EditorDocument.findElement(doc, element);
        if (existing.isEmpty()) {
            error(client.connection, "not_found", "element does not exist");
            return;
        }
        if (clientRev < serverRev && !existing.get().equals(msg.getAsJsonObject("patch"))) {
            // Someone else saved since the client last saw this document; last writer wins, but tell the client.
            conflict(client, msg, serverRev, "document changed since revision " + clientRev + "; your element was applied over it");
        }
        JsonObject patch = msg.getAsJsonObject("patch").deepCopy();
        patch.addProperty("id", element);
        if (!client.session.has(WebApi.SCOPE_ACTIONS) && !Optional.ofNullable(existing.get().get("actions")).equals(Optional.ofNullable(patch.get("actions")))) {
            error(client.connection, "forbidden", "editing actions needs the actions scope");
            return;
        }
        for (Map.Entry<String, JsonElement> e : patch.entrySet()) {
            existing.get().add(e.getKey(), e.getValue());
        }
        for (String k : List.copyOf(existing.get().keySet())) {
            if (!patch.has(k)) {
                existing.get().remove(k);
            }
        }
        writeAndBroadcast(client, kind, id, doc);
    }

    /** Whole-document replace (reorder, add, delete, screen settings). */
    private void doc(Client client, JsonObject msg) {
        if (!client.session.has(WebApi.SCOPE_EDIT)) {
            error(client.connection, "forbidden", "missing edit scope");
            return;
        }
        String docKey = docKey(msg);
        if (docKey == null || !msg.has("document") || !msg.get("document").isJsonObject()) {
            error(client.connection, "bad_message", "doc needs kind, id, revision, document");
            return;
        }
        ProjectLayout kind = kindOf(msg);
        String id = msg.get("id").getAsString();
        long clientRev = msg.has("revision") ? msg.get("revision").getAsLong() : 0;
        long serverRev = revision(kind, id);
        if (clientRev < serverRev && plugin.projectStore().document(kind, id).isPresent()) {
            conflict(client, msg, serverRev, "document changed since revision " + clientRev + "; reload before replacing it");
            return;
        }
        if (!client.session.has(WebApi.SCOPE_ACTIONS) && actionsChanged(plugin.projectStore().document(kind, id), msg.getAsJsonObject("document"))) {
            error(client.connection, "forbidden", "editing actions needs the actions scope");
            return;
        }
        boolean isNew = plugin.projectStore().document(kind, id).isEmpty();
        if (isNew && !client.session.has("create")) {
            error(client.connection, "forbidden", "creating documents needs the create scope");
            return;
        }
        writeAndBroadcast(client, kind, id, msg.getAsJsonObject("document"));
    }

    private void writeAndBroadcast(Client client, ProjectLayout kind, String id, JsonObject doc) {
        Optional<EditLocks.Lock> held = plugin.editLocks().tryAcquire(kind, id, "web:" + client.session.id(), client.session.playerName() + " (web)",
                config.get().editor().lockTimeoutMinutes() * 60_000L);
        if (held.isPresent()) {
            error(client.connection, "locked", "being edited by " + held.get().holderDisplay());
            return;
        }
        try {
            List<ValidationError> errors = plugin.projectStore().write(kind, id, doc, config.get().editor().backups());
            if (!errors.isEmpty()) {
                JsonObject err = JsonUtil.error("invalid", errors.get(0).display());
                err.addProperty("type", "error");
                JsonArray arr = new JsonArray();
                errors.forEach(e -> arr.add(e.display()));
                err.add("errors", arr);
                send(client, err);
                return;
            }
        } catch (IOException e) {
            error(client.connection, "write_failed", e.getMessage());
            return;
        }
        audit.record("ws_save", client.session.playerName(), kind + " " + id);
        bump(kind, id, client.connection.id());
        plugin.scheduler().runMain(plugin::reloadProject);
    }

    private void lock(Client client, JsonObject msg, boolean acquire) {
        String docKey = docKey(msg);
        if (docKey == null) {
            error(client.connection, "bad_message", "lock needs kind and id");
            return;
        }
        ProjectLayout kind = kindOf(msg);
        String id = msg.get("id").getAsString();
        if (acquire) {
            Optional<EditLocks.Lock> held = plugin.editLocks().tryAcquire(kind, id, "web:" + client.session.id(),
                    client.session.playerName() + " (web)", config.get().editor().lockTimeoutMinutes() * 60_000L);
            if (held.isPresent()) {
                JsonObject denied = new JsonObject();
                denied.addProperty("type", "lock-denied");
                denied.addProperty("kind", msg.get("kind").getAsString());
                denied.addProperty("id", id);
                denied.addProperty("by", held.get().holderDisplay());
                send(client, denied);
                return;
            }
        } else {
            plugin.editLocks().release(kind, id, "web:" + client.session.id());
        }
        JsonObject locks = new JsonObject();
        locks.addProperty("type", "locks");
        locks.add("locks", locksJson());
        broadcast(locks, null);
    }

    private void previewMsg(Client client, JsonObject msg) {
        if (!client.session.has(WebApi.SCOPE_PREVIEW)) {
            error(client.connection, "forbidden", "missing preview scope");
            return;
        }
        if (!msg.has("player") || !msg.has("document") || !msg.get("document").isJsonObject()) {
            error(client.connection, "bad_message", "preview needs player, kind, document");
            return;
        }
        String name = msg.get("player").getAsString();
        ProjectLayout kind = kindOf(msg);
        JsonObject doc = msg.getAsJsonObject("document");
        previewPlayers.put(client.connection.id(), name);
        plugin.scheduler().runMain(() -> {
            Player p = Bukkit.getPlayerExact(name);
            JsonObject status = new JsonObject();
            status.addProperty("type", "preview-status");
            status.addProperty("player", name);
            if (p == null) {
                status.addProperty("state", "FAILED");
                status.addProperty("message", "player not online");
            } else {
                Optional<String> err = preview.push(p, kind, doc);
                PreviewService.Status s = preview.status(p);
                status.addProperty("state", err.isPresent() ? "FAILED" : s.state().name());
                status.addProperty("message", err.orElse(s.message()));
            }
            send(client, status);
        });
        audit.record("ws_preview", client.session.playerName(), kind + " -> " + name);
    }

    /** Once a second: preview status transitions for connections that pushed a preview. */
    private void tick() {
        if (previewPlayers.isEmpty()) {
            return;
        }
        for (Map.Entry<String, String> e : previewPlayers.entrySet()) {
            Client client = clients.get(e.getKey());
            if (client == null) {
                continue;
            }
            Player p = Bukkit.getPlayerExact(e.getValue());
            JsonObject status = new JsonObject();
            status.addProperty("type", "preview-status");
            status.addProperty("player", e.getValue());
            if (p == null) {
                status.addProperty("state", "FAILED");
                status.addProperty("message", "player left");
            } else {
                PreviewService.Status s = preview.status(p);
                status.addProperty("state", s.state().name());
                status.addProperty("message", s.message());
            }
            send(client, status);
        }
    }

    // --- helpers -----------------------------------------------------------------------------------------------------------

    private static ProjectLayout kindOf(JsonObject msg) {
        return msg.has("kind") && msg.get("kind").getAsString().equals("hud") ? ProjectLayout.HUD : ProjectLayout.SCREEN;
    }

    private static String docKey(JsonObject msg) {
        if (!msg.has("kind") || !msg.has("id")) {
            return null;
        }
        String id = msg.get("id").getAsString();
        if (!id.matches("^[a-z][a-z0-9_]{0,63}$")) {
            return null;
        }
        return key(kindOf(msg), id);
    }

    /** True when the action lists differ between the stored and the proposed document. */
    static boolean actionsChanged(Optional<JsonObject> before, JsonObject after) {
        JsonArray a = collectActions(before.orElseGet(JsonObject::new));
        JsonArray b = collectActions(after);
        return !a.equals(b);
    }

    private static JsonArray collectActions(JsonObject doc) {
        JsonArray out = new JsonArray();
        for (String id : EditorDocument.allIds(doc)) {
            EditorDocument.findElement(doc, id).ifPresent(el -> {
                JsonObject entry = new JsonObject();
                entry.addProperty("id", id);
                entry.add("actions", el.has("actions") ? el.get("actions") : new JsonObject());
                out.add(entry);
            });
        }
        return out;
    }

    private void conflict(Client client, JsonObject msg, long serverRev, String reason) {
        JsonObject c = new JsonObject();
        c.addProperty("type", "conflict");
        c.addProperty("kind", msg.get("kind").getAsString());
        c.addProperty("id", msg.get("id").getAsString());
        if (msg.has("element")) {
            c.addProperty("element", msg.get("element").getAsString());
        }
        c.addProperty("yourRevision", msg.has("revision") ? msg.get("revision").getAsLong() : 0);
        c.addProperty("serverRevision", serverRev);
        c.addProperty("message", reason);
        send(client, c);
    }

    private Optional<JsonObject> changedMessage(ProjectLayout kind, String id, long revision, String by) {
        Optional<JsonObject> doc = plugin.projectStore().document(kind, id);
        if (doc.isEmpty()) {
            return Optional.empty();
        }
        JsonObject msg = new JsonObject();
        msg.addProperty("type", "changed");
        msg.addProperty("kind", kind == ProjectLayout.SCREEN ? "screen" : "hud");
        msg.addProperty("id", id);
        msg.addProperty("revision", revision);
        msg.addProperty("by", by);
        msg.add("document", doc.get());
        return Optional.of(msg);
    }

    private void broadcastChanged(ProjectLayout kind, String id, long revision, String by) {
        changedMessage(kind, id, revision, by).ifPresent(m -> broadcast(m, null));
    }

    /** Project reload (in-game save, /uiforge reload): every document may have changed; bump those whose text differs. */
    private final Map<String, String> lastSeenText = new ConcurrentHashMap<>();

    private void onProjectReloaded(Project p) {
        for (ProjectLayout kind : new ProjectLayout[] {ProjectLayout.SCREEN, ProjectLayout.HUD}) {
            for (Map.Entry<String, JsonObject> e : plugin.projectStore().documents(kind).entrySet()) {
                String k = key(kind, e.getKey());
                String text = e.getValue().toString();
                String previous = lastSeenText.put(k, text);
                if (previous != null && !previous.equals(text)) {
                    long rev = revisions.computeIfAbsent(k, kk -> new AtomicLong(1)).incrementAndGet();
                    broadcastChanged(kind, e.getKey(), rev, "server");
                } else if (previous == null) {
                    revisions.computeIfAbsent(k, kk -> new AtomicLong(1));
                }
            }
        }
        JsonObject images = new JsonObject();
        images.addProperty("type", "images");
        images.add("images", imagesJson(p));
        broadcast(images, null);
    }

    public JsonObject projectSnapshot() {
        Project p = plugin.project();
        JsonObject o = new JsonObject();
        JsonObject screens = new JsonObject();
        for (Map.Entry<String, JsonObject> e : plugin.projectStore().documents(ProjectLayout.SCREEN).entrySet()) {
            JsonObject entry = new JsonObject();
            entry.addProperty("revision", revision(ProjectLayout.SCREEN, e.getKey()));
            entry.add("document", e.getValue());
            screens.add(e.getKey(), entry);
        }
        o.add("screens", screens);
        JsonObject huds = new JsonObject();
        for (Map.Entry<String, JsonObject> e : plugin.projectStore().documents(ProjectLayout.HUD).entrySet()) {
            JsonObject entry = new JsonObject();
            entry.addProperty("revision", revision(ProjectLayout.HUD, e.getKey()));
            entry.add("document", e.getValue());
            huds.add(e.getKey(), entry);
        }
        o.add("huds", huds);
        o.add("images", imagesJson(p));
        JsonObject lang = new JsonObject();
        p.lang().forEach((locale, table) -> {
            JsonObject strings = new JsonObject();
            table.strings().forEach(strings::addProperty);
            lang.add(locale, strings);
        });
        o.add("lang", lang);
        JsonObject settings = new JsonObject();
        JsonArray steps = new JsonArray();
        p.config().pack().settings().scaleSteps().forEach(steps::add);
        settings.add("scale-steps", steps);
        settings.addProperty("max-glyph-height", p.config().pack().settings().maxGlyphHeight());
        settings.addProperty("default-gui-width", p.config().calibration().defaultGuiWidth());
        settings.addProperty("default-gui-height", p.config().calibration().defaultGuiHeight());
        settings.addProperty("grid", p.config().editor().grid());
        settings.addProperty("locale", p.config().locale());
        o.add("settings", settings);
        JsonArray problems = new JsonArray();
        p.problems().forEach(d -> problems.add(d.display()));
        o.add("problems", problems);
        o.add("locks", locksJson());
        return o;
    }

    private JsonObject imagesJson(Project p) {
        JsonObject images = new JsonObject();
        for (ImageEntry entry : p.images().images().values()) {
            JsonObject img = new JsonObject();
            img.addProperty("file", entry.file());
            p.image(entry.key()).ifPresent(info -> {
                img.addProperty("width", info.width());
                img.addProperty("height", info.height());
                img.addProperty("frameWidth", info.frameWidth());
                img.addProperty("frameHeight", info.frameHeight());
            });
            img.addProperty("frames", entry.frames().count());
            img.addProperty("direction", entry.frames().direction().name().toLowerCase(java.util.Locale.ROOT));
            images.add(entry.key(), img);
        }
        return images;
    }

    private JsonObject locksJson() {
        JsonObject o = new JsonObject();
        plugin.editLocks().all().forEach((k, v) -> o.addProperty(k, v.holderDisplay()));
        return o;
    }

    private void send(Client client, JsonObject msg) {
        if (client.connection.isOpen()) {
            client.connection.sendText(JsonUtil.GSON.toJson(msg));
        }
    }

    private void broadcast(JsonObject msg, String exceptConnection) {
        String text = JsonUtil.GSON.toJson(msg);
        for (Client c : clients.values()) {
            if (exceptConnection != null && c.connection.id().equals(exceptConnection)) {
                continue;
            }
            if (c.connection.isOpen()) {
                c.connection.sendText(text);
            }
        }
    }

    private void error(Connection connection, String code, String message) {
        JsonObject o = JsonUtil.error(code, message);
        o.addProperty("type", "error");
        connection.sendText(JsonUtil.GSON.toJson(o));
    }

    public int connectionCount() {
        return clients.size();
    }
}
