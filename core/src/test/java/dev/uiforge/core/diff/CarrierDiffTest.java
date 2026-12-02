package dev.uiforge.core.diff;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.uiforge.core.glyph.GlyphText;
import dev.uiforge.core.glyph.Span;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class CarrierDiffTest {

    private static GlyphText text(String s) {
        return new GlyphText(List.of(Span.glyph("f", s)));
    }

    @Test
    void onlyChangedSlotsProduceChanges() {
        Map<String, GlyphText> prev = Map.of("boss0", text("a"), "boss1", text("b"), "action", text("c"));
        Map<String, GlyphText> next = Map.of("boss0", text("a"), "boss1", text("B"), "title", text("t"));
        List<CarrierDiff.Change<String>> changes = CarrierDiff.diff(prev, next);
        assertEquals(3, changes.size());
        assertTrue(changes.contains(new CarrierDiff.Change.Set<>("boss1", text("B"))));
        assertTrue(changes.contains(new CarrierDiff.Change.Set<>("title", text("t"))));
        assertTrue(changes.contains(new CarrierDiff.Change.Clear<>("action")));
        assertTrue(CarrierDiff.diff(next, next).isEmpty());
    }
}
