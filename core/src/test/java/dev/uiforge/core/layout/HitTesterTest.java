package dev.uiforge.core.layout;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.uiforge.core.model.Actions;
import dev.uiforge.core.model.Anchor;
import dev.uiforge.core.model.Common;
import dev.uiforge.core.model.Element;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import org.junit.jupiter.api.Test;

class HitTesterTest {

    private final LayoutEngine engine = new LayoutEngine(k -> Optional.of(new Size(100, 100)), VanillaFontMetrics.INSTANCE,
            ScaleSteps.DEFAULT);
    private final Viewport vp = new Viewport(320, 180, true);

    private static Element.Button button(String id, int x, int y, int w, int h, int z, boolean locked) {
        return new Element.Button(new Common(id, Anchor.TOP_LEFT, x, y, z, true, Optional.empty(), locked), Optional.empty(),
                w, h, 1, 1, Optional.empty(), Optional.empty(), Map.of(), Optional.empty(), Optional.empty(), Actions.EMPTY);
    }

    @Test
    void topmostByZWinsThenDocumentOrder() {
        Element.Button low = button("low", 0, 0, 50, 50, 0, false);
        Element.Button high = button("high", 10, 10, 50, 50, 5, false);
        Element.Button later = button("later", 20, 20, 50, 50, 5, false);
        List<Placed> placed = engine.layout(List.of(later, high, low), vp, VerticalReference.TOP);
        assertEquals("high", HitTester.hit(placed, 25, 25, false).orElseThrow().element().id(), "same z: later in document wins");
        assertEquals("later", HitTester.hit(placed, 65, 65, false).orElseThrow().element().id());
        assertEquals("high", HitTester.hit(placed, 12, 12, false).orElseThrow().element().id());
        assertEquals("low", HitTester.hit(placed, 2, 2, false).orElseThrow().element().id());
        assertTrue(HitTester.hit(placed, 200, 200, false).isEmpty());
    }

    @Test
    void edgesAreHalfOpen() {
        List<Placed> placed = engine.layout(List.of(button("b", 10, 10, 20, 20, 0, false)), vp, VerticalReference.TOP);
        assertTrue(HitTester.hit(placed, 10, 10, false).isPresent());
        assertTrue(HitTester.hit(placed, 29, 29, false).isPresent());
        assertTrue(HitTester.hit(placed, 30, 30, false).isEmpty());
        assertTrue(HitTester.hit(placed, 9, 15, false).isEmpty());
    }

    @Test
    void lockedElementsAndNonInteractiveOnesAreFilteredOnRequest() {
        Element.Button locked = button("locked", 0, 0, 50, 50, 9, true);
        Element.Image img = new Element.Image(new Common("img", Anchor.TOP_LEFT, 0, 0, 1, true, Optional.empty(), false),
                "x", OptionalInt.empty(), OptionalInt.empty(), 1, 1, Optional.empty(), Optional.empty());
        Element.Button under = button("under", 0, 0, 50, 50, 0, false);
        List<Placed> placed = engine.layout(List.of(under, img, locked), vp, VerticalReference.TOP);
        assertEquals("locked", HitTester.hit(placed, 5, 5, false).orElseThrow().element().id());
        assertEquals("img", HitTester.hit(placed, 5, 5, true).orElseThrow().element().id());
        assertEquals("locked", HitTester.hitInteractive(placed, 5, 5).orElseThrow().element().id(), "runtime ignores the editor lock");
    }
}
