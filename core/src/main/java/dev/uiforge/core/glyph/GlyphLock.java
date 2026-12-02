package dev.uiforge.core.glyph;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.Map;
import java.util.TreeMap;

/** Immutable snapshot of {@code glyphs.lock.yml}: code point allocations that must never change. */
public record GlyphLock(int nextCodepoint, Map<String, Integer> glyphs, Map<String, Integer> spaces) {

    public static final GlyphLock EMPTY = new GlyphLock(Codepoints.FIRST, Map.of(), Map.of());

    public GlyphLock {
        glyphs = Map.copyOf(glyphs);
        spaces = Map.copyOf(spaces);
    }

    /** Document in the {@code glyphsLockFile} schema shape (keys sorted for stable files). */
    public JsonObject toJson() {
        JsonObject o = new JsonObject();
        o.addProperty("schema", 1);
        o.addProperty("next-codepoint", nextCodepoint);
        JsonObject g = new JsonObject();
        new TreeMap<>(glyphs).forEach(g::addProperty);
        o.add("glyphs", g);
        JsonObject s = new JsonObject();
        new TreeMap<>(spaces).forEach(s::addProperty);
        o.add("spaces", s);
        return o;
    }

    public static GlyphLock fromJson(JsonObject o) {
        Map<String, Integer> glyphs = new TreeMap<>();
        for (Map.Entry<String, JsonElement> e : o.getAsJsonObject("glyphs").entrySet()) {
            glyphs.put(e.getKey(), e.getValue().getAsInt());
        }
        Map<String, Integer> spaces = new TreeMap<>();
        for (Map.Entry<String, JsonElement> e : o.getAsJsonObject("spaces").entrySet()) {
            spaces.put(e.getKey(), e.getValue().getAsInt());
        }
        return new GlyphLock(o.get("next-codepoint").getAsInt(), glyphs, spaces);
    }
}
