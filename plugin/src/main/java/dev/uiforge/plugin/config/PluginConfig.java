package dev.uiforge.plugin.config;

import com.google.gson.JsonObject;
import dev.uiforge.core.model.ModelParser;
import dev.uiforge.core.model.PackSettings;
import dev.uiforge.web.WebServerSettings;
import java.util.Optional;

/** Typed view of a validated {@code config.yml}. Every section has defaults matching the schema. */
public record PluginConfig(String locale, boolean debug, Pack pack, Web web, Hud hud, Editor editor, Actions actions,
                           Calibration calibration) {

    public record Pack(PackSettings settings, String publicUrl, boolean required, String prompt, int rebuildDebounceTicks,
                       boolean hideBossBarFrame) { }

    public record Web(boolean enabled, WebServerSettings settings, int tokenTtlSeconds, int sessionTtlMinutes,
                      int maxUploadKb, int maxRequestKb, int requestsPerMinute, int uploadsPerMinute, boolean auditLog) { }

    public enum ConflictStrategy { OVERRIDE, YIELD, SHARE }

    public record Hud(int bossbarSlots, boolean actionBar, boolean title, ConflictStrategy conflict, int yieldTicks) { }

    public record Editor(int autosaveSeconds, int backups, int grid, boolean snap, int lockTimeoutMinutes) { }

    public record Actions(boolean allowRunAsConsole, int commandCooldownTicks) { }

    public record Calibration(boolean promptOnFirstEdgeAnchor, int defaultGuiWidth, int defaultGuiHeight) { }

    public static PluginConfig from(JsonObject o) {
        JsonObject pack = obj(o, "pack");
        JsonObject web = obj(o, "web-server");
        JsonObject rate = obj(web, "rate-limit");
        JsonObject hud = obj(o, "hud");
        JsonObject conflict = obj(hud, "conflict");
        JsonObject editor = obj(o, "editor");
        JsonObject actions = obj(o, "actions");
        JsonObject calibration = obj(o, "calibration");
        return new PluginConfig(
                str(o, "locale", "en"),
                bool(o, "debug", false),
                new Pack(ModelParser.packSettings(o), str(pack, "public-url", ""), bool(pack, "required", false),
                        str(pack, "prompt", ""), integer(pack, "rebuild-debounce-ticks", 20),
                        bool(pack, "hide-boss-bar-frame", false)),
                new Web(bool(web, "enabled", true),
                        new WebServerSettings(str(web, "bind", "127.0.0.1"), integer(web, "port", 8085),
                                str(web, "public-url", ""), bool(web, "allow-remote-bind", false)),
                        integer(web, "token-ttl-seconds", 300), integer(web, "session-ttl-minutes", 120),
                        integer(web, "max-upload-kb", 2048), integer(web, "max-request-kb", 1024),
                        integer(rate, "requests-per-minute", 300), integer(rate, "uploads-per-minute", 20),
                        bool(web, "audit-log", true)),
                new Hud(integer(hud, "bossbar-slots", 4), bool(hud, "action-bar", true), bool(hud, "title", true),
                        ConflictStrategy.valueOf(str(conflict, "strategy", "SHARE")), integer(conflict, "yield-ticks", 60)),
                new Editor(integer(editor, "autosave-seconds", 30), integer(editor, "backups", 10), integer(editor, "grid", 8),
                        bool(editor, "snap", true), integer(editor, "lock-timeout-minutes", 30)),
                new Actions(bool(actions, "allow-run-as-console", false), integer(actions, "command-cooldown-ticks", 4)),
                new Calibration(bool(calibration, "prompt-on-first-edge-anchor", true),
                        integer(calibration, "default-gui-width", 427), integer(calibration, "default-gui-height", 240)));
    }

    public static PluginConfig defaults() {
        return from(new JsonObject());
    }

    /** Base URL players download the pack from, without trailing slash. */
    public String packBaseUrl() {
        String url = pack.publicUrl().isBlank() ? web.settings().effectivePublicUrl() : pack.publicUrl();
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }

    public Optional<String> packPrompt() {
        return pack.prompt().isBlank() ? Optional.empty() : Optional.of(pack.prompt());
    }

    private static JsonObject obj(JsonObject o, String key) {
        return o != null && o.has(key) && o.get(key).isJsonObject() ? o.getAsJsonObject(key) : new JsonObject();
    }

    private static String str(JsonObject o, String key, String def) {
        return o.has(key) && !o.get(key).isJsonNull() ? o.get(key).getAsString() : def;
    }

    private static int integer(JsonObject o, String key, int def) {
        return o.has(key) && !o.get(key).isJsonNull() ? o.get(key).getAsInt() : def;
    }

    private static boolean bool(JsonObject o, String key, boolean def) {
        return o.has(key) && !o.get(key).isJsonNull() ? o.get(key).getAsBoolean() : def;
    }
}
