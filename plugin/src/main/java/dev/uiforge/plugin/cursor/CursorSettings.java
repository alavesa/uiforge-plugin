package dev.uiforge.plugin.cursor;

import com.google.gson.JsonObject;
import java.util.Optional;

/** Typed {@code cursor.yml}. */
public record CursorSettings(Mode mode, RendererKind renderer, Optional<String> image, int hotspotX, int hotspotY,
                             double sensitivity, double precisionMultiplier, boolean invertY, double recenterDegrees,
                             int clampMargin, Smoothing smoothing, String hiddenItemMaterial, String hiddenItemModel,
                             boolean scrollEnabled, int stepsPerNotch, Key closeKey, Key shortcutKey, Safety safety,
                             int slotGridRows, String slotGridTitle) {

    public enum Mode { AUTO, RECENTER, CAMERA_PIN, SLOT_GRID }

    public enum RendererKind { AUTO, GLYPH, DISPLAY }

    public enum Filter { NONE, ONE_EURO, SPRING }

    public enum Key { SWAP_HAND, DROP, NONE }

    public record Smoothing(Filter filter, double extrapolateTicks, double minCutoff, double beta, double dCutoff,
                            double springFrequency, double springDamping) { }

    public record Safety(int timeoutSeconds, boolean backdrop, boolean blockDamage, boolean blockItemPickup, boolean blockItemDrop) { }

    public static CursorSettings from(JsonObject o) {
        JsonObject hotspot = obj(o, "hotspot");
        JsonObject smoothing = obj(o, "smoothing");
        JsonObject oneEuro = obj(smoothing, "one-euro");
        JsonObject spring = obj(smoothing, "spring");
        JsonObject hidden = obj(obj(o, "right-click"), "hidden-item");
        JsonObject scroll = obj(o, "scroll");
        JsonObject keys = obj(o, "keys");
        JsonObject safety = obj(o, "safety");
        JsonObject grid = obj(o, "slot-grid");
        return new CursorSettings(
                Mode.valueOf(str(o, "mode", "AUTO")),
                RendererKind.valueOf(str(o, "renderer", "AUTO")),
                o.has("image") ? Optional.of(o.get("image").getAsString()) : Optional.empty(),
                integer(hotspot, "x", 0), integer(hotspot, "y", 0),
                dbl(o, "sensitivity", 4), dbl(o, "precision-multiplier", 0.25), bool(o, "invert-y", false),
                dbl(o, "recenter-degrees", 5), integer(o, "clamp-margin", 64),
                new Smoothing(Filter.valueOf(str(smoothing, "filter", "ONE_EURO")), dbl(smoothing, "extrapolate-ticks", 1),
                        dbl(oneEuro, "min-cutoff", 1.0), dbl(oneEuro, "beta", 0.05), dbl(oneEuro, "d-cutoff", 1.0),
                        dbl(spring, "frequency", 12), dbl(spring, "damping", 1)),
                str(hidden, "material", "PAPER"), str(hidden, "item-model", "uiforge:cursor_hand"),
                bool(scroll, "enabled", true), integer(scroll, "steps-per-notch", 1),
                Key.valueOf(str(keys, "close", "SWAP_HAND")), Key.valueOf(str(keys, "shortcut", "DROP")),
                new Safety(integer(safety, "timeout-seconds", 600), bool(safety, "backdrop", true), bool(safety, "block-damage", true),
                        bool(safety, "block-item-pickup", true), bool(safety, "block-item-drop", true)),
                integer(grid, "rows", 6), str(grid, "title", "Menu"));
    }

    public static CursorSettings defaults() {
        return from(new JsonObject());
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

    private static double dbl(JsonObject o, String key, double def) {
        return o.has(key) && !o.get(key).isJsonNull() ? o.get(key).getAsDouble() : def;
    }

    private static boolean bool(JsonObject o, String key, boolean def) {
        return o.has(key) && !o.get(key).isJsonNull() ? o.get(key).getAsBoolean() : def;
    }
}
