package dev.uiforge.core.glyph;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;

/**
 * Append-only code point allocation. Existing keys always return the code point they were given, new keys get the
 * next free one. Thread-safe through synchronisation; allocation is rare (layout of a new combination), lookups
 * are cached by callers in built {@code GlyphText}s.
 */
public final class GlyphAllocator {

    /** Thrown when every private-use code point is taken. */
    public static final class ExhaustedException extends RuntimeException {
        public ExhaustedException() {
            super("all " + Codepoints.capacity() + " private-use code points are allocated");
        }
    }

    private final Map<String, Integer> glyphs = new HashMap<>();
    private final Map<String, Integer> spaces = new HashMap<>();
    private final Map<Integer, String> byCodepoint = new HashMap<>();
    private int next;
    private boolean dirty;

    public GlyphAllocator(GlyphLock lock) {
        this.next = Math.max(lock.nextCodepoint(), Codepoints.FIRST);
        glyphs.putAll(lock.glyphs());
        spaces.putAll(lock.spaces());
        lock.glyphs().forEach((k, cp) -> byCodepoint.put(cp, "glyph:" + k));
        lock.spaces().forEach((k, cp) -> byCodepoint.put(cp, "space:" + k));
    }

    public synchronized int glyph(GlyphKey key) {
        return glyphs.computeIfAbsent(key.encode(), k -> take("glyph:" + k));
    }

    /** Code point of the space glyph with the given signed quarter-pixel advance. */
    public synchronized int space(int quarters) {
        if (quarters == 0) {
            throw new IllegalArgumentException("zero advance has no glyph");
        }
        return spaces.computeIfAbsent(SpaceDecomposer.key(quarters), k -> take("space:" + k));
    }

    private int take(String owner) {
        int cp = next;
        if (cp < 0 || cp > Codepoints.LAST) {
            throw new ExhaustedException();
        }
        if (!Codepoints.isAllowed(cp)) {
            cp = Codepoints.next(cp);
        }
        while (cp >= 0 && byCodepoint.containsKey(cp)) {
            cp = Codepoints.next(cp);
        }
        if (cp < 0) {
            throw new ExhaustedException();
        }
        byCodepoint.put(cp, owner);
        next = Codepoints.next(cp);
        dirty = true;
        return cp;
    }

    /** True when something was allocated since the last {@link #snapshot()}. */
    public synchronized boolean isDirty() {
        return dirty;
    }

    /** Current state for persisting; clears the dirty flag. */
    public synchronized GlyphLock snapshot() {
        dirty = false;
        return new GlyphLock(next < 0 ? Codepoints.LAST + 1 : next, new TreeMap<>(glyphs), new TreeMap<>(spaces));
    }

    /** All allocated glyph keys (decoded), sorted. */
    public synchronized Map<GlyphKey, Integer> glyphs() {
        TreeMap<GlyphKey, Integer> out = new TreeMap<>();
        glyphs.forEach((k, cp) -> out.put(GlyphKey.decode(k), cp));
        return Collections.unmodifiableMap(out);
    }

    /** All allocated space advances (quarters) and their code points, sorted by advance. */
    public synchronized Map<Integer, Integer> spaces() {
        TreeMap<Integer, Integer> out = new TreeMap<>();
        spaces.forEach((k, cp) -> out.put(SpaceDecomposer.parseKey(k), cp));
        return Collections.unmodifiableMap(out);
    }

    public synchronized int allocatedCount() {
        return byCodepoint.size();
    }
}
