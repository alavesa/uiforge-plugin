package dev.uiforge.core.layout;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.uiforge.core.model.Anchor;
import dev.uiforge.core.model.Common;
import dev.uiforge.core.model.Element;
import dev.uiforge.core.model.TextStyle;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import org.junit.jupiter.api.Test;

class LayoutEngineTest {

    private static final ImageSizes SIZES = key -> switch (key) {
        case "panel" -> Optional.of(new Size(160, 90));
        case "icon" -> Optional.of(new Size(16, 16));
        default -> Optional.empty();
    };
    private final LayoutEngine engine = new LayoutEngine(SIZES, VanillaFontMetrics.INSTANCE, ScaleSteps.DEFAULT);
    private final Viewport vp = new Viewport(320, 180, true);

    private static Element.Image image(String id, Anchor anchor, int x, int y, String img, double scale) {
        return new Element.Image(new Common(id, anchor, x, y, 0, true, Optional.empty(), false), img,
                OptionalInt.empty(), OptionalInt.empty(), scale, 1.0, Optional.empty(), Optional.empty());
    }

    @Test
    void centerAnchorCentersTheElement() {
        List<Placed> out = engine.layout(List.of(image("bg", Anchor.CENTER, 0, 0, "panel", 1)), vp, VerticalReference.TOP);
        Placed p = out.get(0);
        assertEquals(80, p.x());
        assertEquals(45, p.y());
        assertEquals(160, p.width());
        assertEquals(90, p.height());
        assertTrue(p.exactX(), "centre is exact horizontally");
        assertFalse(p.exactY(), "vertical centre on a TOP carrier depends on the viewport height");
    }

    @Test
    void cornerAnchorsMeasureFromTheirCorner() {
        Placed p = engine.layout(List.of(image("i", Anchor.BOTTOM_RIGHT, -12, -12, "icon", 1)), vp, VerticalReference.BOTTOM).get(0);
        assertEquals(320 - 12 - 16, p.x());
        assertEquals(180 - 12 - 16, p.y());
        assertFalse(p.exactX());
        assertTrue(p.exactY(), "bottom on a BOTTOM carrier is exact");
    }

    @Test
    void topCenterIsExactOnBossBarCarrier() {
        Placed p = engine.layout(List.of(image("i", Anchor.TOP_CENTER, 0, 4, "icon", 1)), vp, VerticalReference.TOP).get(0);
        assertEquals(152, p.x());
        assertEquals(4, p.y());
        assertTrue(p.exactX() && p.exactY());
    }

    @Test
    void scaleIsQuantisedAndSizesFollow() {
        Placed p = engine.layout(List.of(image("i", Anchor.TOP_LEFT, 0, 0, "icon", 1.4)), vp, VerticalReference.TOP).get(0);
        assertEquals(1.5, p.scale());
        assertEquals(24, p.width());
        assertEquals(24, p.height());
    }

    @Test
    void explicitWidthKeepsAspectRatio() {
        Element.Image e = new Element.Image(Common.at("i", Anchor.TOP_LEFT, 0, 0), "panel", OptionalInt.of(80),
                OptionalInt.empty(), 1, 1, Optional.empty(), Optional.empty());
        Placed p = engine.layout(List.of(e), vp, VerticalReference.TOP).get(0);
        assertEquals(80, p.width());
        assertEquals(45, p.height());
    }

    @Test
    void groupsOffsetChildrenAndPropagateZAndExactness() {
        Element.Image child = image("c", Anchor.CENTER, 10, 0, "icon", 1);
        Element.Group g = new Element.Group(new Common("g", Anchor.BOTTOM_LEFT, 20, -20, 5, true, Optional.empty(), false),
                List.of(child));
        Placed p = engine.layout(List.of(g), vp, VerticalReference.TOP).get(0);
        assertEquals("c", p.element().id());
        assertEquals(20 + 10 - 8, p.x());
        assertEquals(180 - 20 - 8, p.y());
        assertEquals(5, p.z());
        assertFalse(p.exactX(), "child of a left-anchored group is an estimate");
        assertEquals(Optional.of("g"), p.group());
    }

    @Test
    void hiddenElementsAreSkippedAndOrderIsZThenDocument() {
        Element.Image a = image("a", Anchor.TOP_LEFT, 0, 0, "icon", 1);
        Element.Image hidden = new Element.Image(new Common("h", Anchor.TOP_LEFT, 0, 0, 99, false, Optional.empty(), false),
                "icon", OptionalInt.empty(), OptionalInt.empty(), 1, 1, Optional.empty(), Optional.empty());
        Element.Image top = new Element.Image(new Common("t", Anchor.TOP_LEFT, 0, 0, 10, true, Optional.empty(), false),
                "icon", OptionalInt.empty(), OptionalInt.empty(), 1, 1, Optional.empty(), Optional.empty());
        Element.Image b = image("b", Anchor.TOP_LEFT, 0, 0, "icon", 1);
        List<Placed> out = engine.layout(List.of(top, a, hidden, b), vp, VerticalReference.TOP);
        assertEquals(List.of("a", "b", "t"), out.stream().map(p -> p.element().id()).toList());
    }

    @Test
    void textIsMeasuredAndAligned() {
        TextStyle left = new TextStyle("Hi", TextStyle.DEFAULT_FONT, dev.uiforge.core.model.Rgb.WHITE, false,
                Optional.empty(), false, false, TextStyle.Align.LEFT, OptionalInt.empty());
        Element.Text t = new Element.Text(Common.at("t", Anchor.TOP_LEFT, 5, 5), left);
        Placed p = engine.layout(List.of(t), vp, VerticalReference.TOP).get(0);
        assertEquals(5, p.x());
        assertEquals(VanillaFontMetrics.INSTANCE.width("Hi", false), p.width());
        assertEquals(9, p.height());
        Element.Text centered = new Element.Text(Common.at("c", Anchor.CENTER, 0, 0), TextStyle.plain("Hi"));
        Placed pc = engine.layout(List.of(centered), vp, VerticalReference.CENTER).get(0);
        assertEquals(160 - p.width() / 2, pc.x());
        assertTrue(pc.exactX() && pc.exactY());
    }

    @Test
    void unknownImageLaysOutAsZeroSize() {
        Placed p = engine.layout(List.of(image("i", Anchor.CENTER, 0, 0, "missing", 1)), vp, VerticalReference.TOP).get(0);
        assertEquals(0, p.width());
    }
}
