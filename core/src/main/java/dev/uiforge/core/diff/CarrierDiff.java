package dev.uiforge.core.diff;

import dev.uiforge.core.glyph.GlyphText;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Computes what must be resent when a player's HUD state changes: for every carrier slot, either an update (text
 * differs), a clear (slot no longer used) or nothing. {@link GlyphText} equality is structural, so an unchanged
 * frame costs no packet.
 */
public final class CarrierDiff {

    public sealed interface Change<K> {
        K slot();

        record Set<K>(K slot, GlyphText text) implements Change<K> { }

        record Clear<K>(K slot) implements Change<K> { }
    }

    private CarrierDiff() {
    }

    public static <K> List<Change<K>> diff(Map<K, GlyphText> previous, Map<K, GlyphText> next) {
        List<Change<K>> out = new ArrayList<>();
        Set<K> seen = new HashSet<>();
        for (Map.Entry<K, GlyphText> e : next.entrySet()) {
            seen.add(e.getKey());
            GlyphText old = previous.get(e.getKey());
            if (old == null || !old.equals(e.getValue())) {
                out.add(new Change.Set<>(e.getKey(), e.getValue()));
            }
        }
        for (K slot : previous.keySet()) {
            if (!seen.contains(slot)) {
                out.add(new Change.Clear<>(slot));
            }
        }
        return out;
    }
}
