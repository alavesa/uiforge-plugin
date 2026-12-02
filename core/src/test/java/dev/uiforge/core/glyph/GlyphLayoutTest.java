package dev.uiforge.core.glyph;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.uiforge.core.layout.CarrierGeometry;
import dev.uiforge.core.layout.LayoutEngine;
import dev.uiforge.core.layout.Placed;
import dev.uiforge.core.layout.ScaleSteps;
import dev.uiforge.core.layout.Size;
import dev.uiforge.core.layout.VanillaFontMetrics;
import dev.uiforge.core.layout.VerticalReference;
import dev.uiforge.core.layout.Viewport;
import dev.uiforge.core.model.Anchor;
import dev.uiforge.core.model.Common;
import dev.uiforge.core.model.Element;
import dev.uiforge.core.model.Frames;
import dev.uiforge.core.model.Rgb;
import dev.uiforge.core.model.TextStyle;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import org.junit.jupiter.api.Test;

class GlyphLayoutTest {

    private static ImageInfo opaque(String key, int w, int h, Frames frames) {
        int[] px = new int[w * h];
        java.util.Arrays.fill(px, 0xFF336699);
        return new ImageInfo(key, w, h, frames, px);
    }

    private final Map<String, ImageInfo> images = Map.of(
            "panel", opaque("panel", 160, 90, Frames.SINGLE),
            "tall", opaque("tall", 20, 600, Frames.SINGLE),
            "strip", opaque("strip", 16, 128, new Frames(8, Frames.Direction.VERTICAL)));
    private final GlyphAllocator allocator = new GlyphAllocator(GlyphLock.EMPTY);
    private final GlyphLayout layout = new GlyphLayout(allocator, k -> Optional.ofNullable(images.get(k)), 255);
    private final LayoutEngine engine = new LayoutEngine(
            k -> Optional.ofNullable(images.get(k)).map(i -> new Size(i.frameWidth(), i.frameHeight())),
            VanillaFontMetrics.INSTANCE, ScaleSteps.DEFAULT);
    private final Viewport vp = new Viewport(320, 180, true);

    private static int netAdvanceQuarters(GlyphText text, GlyphAllocator allocator, Map<String, ImageInfo> images,
                                          GlyphLayout.Requirements req) {
        // Re-derives the total advance of the payload from its spans: spaces by their lock advance, glyphs by the
        // client formula, text by the font variant. Must be zero for the centring trick to hold.
        Map<Integer, Integer> spaceByCp = new java.util.HashMap<>();
        allocator.spaces().forEach((q, cp) -> spaceByCp.put(cp, q));
        Map<Integer, GlyphKey> glyphByCp = new java.util.HashMap<>();
        allocator.glyphs().forEach((k, cp) -> glyphByCp.put(cp, k));
        int total = 0;
        for (Span s : text.spans()) {
            if (s.font().equals(Fonts.SPACE)) {
                for (int i = 0; i < s.text().length(); ) {
                    int cp = s.text().codePointAt(i);
                    total += spaceByCp.get(cp);
                    i += Character.charCount(cp);
                }
            } else if (s.font().equals(Fonts.UI)) {
                for (int i = 0; i < s.text().length(); ) {
                    int cp = s.text().codePointAt(i);
                    GlyphKey k = glyphByCp.get(cp);
                    int adv;
                    int tileMark = k.image().indexOf("__t");
                    if (tileMark >= 0) {
                        String[] parts = k.image().substring(tileMark + 3).split("_");
                        ImageInfo info = images.get(k.image().substring(0, tileMark));
                        int y0 = Integer.parseInt(parts[0]);
                        int h = Integer.parseInt(parts[1]);
                        adv = GlyphLayout.advance(info.visibleWidth(k.frame(), y0, h), k.height(), h);
                    } else {
                        ImageInfo info = images.get(k.image());
                        adv = GlyphLayout.advance(info.visibleWidth(k.frame()), k.height(), info.frameHeight());
                    }
                    total += adv * 4;
                    i += Character.charCount(cp);
                }
            } else {
                TextFontVariant v = req.textFonts().stream().filter(f -> Fonts.text(f).equals(s.font())).findFirst().orElseThrow();
                total += v.width(s.text(), s.bold()) * 4;
            }
        }
        return total;
    }

    @Test
    void imageOnBossBarResolvesAscentAndReturnsPen() {
        Element.Image img = new Element.Image(Common.at("bg", Anchor.TOP_CENTER, 0, 10), "panel", OptionalInt.empty(),
                OptionalInt.empty(), 1, 1, Optional.empty(), Optional.empty());
        List<Placed> placed = engine.layout(List.of(img), vp, VerticalReference.TOP);
        CarrierGeometry carrier = CarrierGeometry.bossBar(vp, 0);
        GlyphLayout.Result r = layout.render(placed, carrier, GlyphLayout.RenderState.STATIC, "test");
        assertFalse(r.hasErrors(), r.diagnostics().toString());
        GlyphKey key = r.requirements().glyphs().iterator().next();
        assertEquals("panel", key.image());
        assertEquals(90, key.height());
        // top = originY + (7 - ascent) => ascent = 7 - (10 - 3) = 0
        assertEquals(0, key.ascent());
        assertEquals(0, netAdvanceQuarters(r.text(), allocator, images, r.requirements()));
        assertEquals(0, r.requirements().tiles().size());
        // first span moves to x = 80 - 160 = -80 px from centre: the panel's left edge
        Span first = r.text().spans().get(0);
        assertEquals(Fonts.SPACE, first.font());
        int moved = 0;
        for (int i = 0; i < first.text().length(); ) {
            int cp = first.text().codePointAt(i);
            moved += allocator.spaces().entrySet().stream().filter(e -> e.getValue() == cp).findFirst().orElseThrow().getKey();
            i += Character.charCount(cp);
        }
        assertEquals(SpaceDecomposer.px(-80), moved);
    }

    @Test
    void tallImagesAreTiledWithinTheAtlas() {
        Element.Image img = new Element.Image(Common.at("t", Anchor.TOP_CENTER, 0, 0), "tall", OptionalInt.empty(),
                OptionalInt.empty(), 1, 1, Optional.empty(), Optional.empty());
        GlyphLayout.Result r = layout.render(engine.layout(List.of(img), vp, VerticalReference.TOP),
                CarrierGeometry.bossBar(vp, 0), GlyphLayout.RenderState.STATIC, "test");
        assertFalse(r.hasErrors(), r.diagnostics().toString());
        assertEquals(3, r.requirements().tiles().size(), "600 px needs three tiles of <= 255");
        int totalHeight = r.requirements().glyphs().stream().mapToInt(GlyphKey::height).sum();
        assertEquals(600, totalHeight);
        assertTrue(r.requirements().glyphs().stream().allMatch(k -> k.height() <= 255 && k.ascent() <= k.height()));
        assertEquals(0, netAdvanceQuarters(r.text(), allocator, images, r.requirements()));
    }

    @Test
    void frameStripsUseTheRequestedFrame() {
        Element.Image img = new Element.Image(Common.at("s", Anchor.TOP_CENTER, 0, 0), "strip", OptionalInt.empty(),
                OptionalInt.empty(), 1, 1, Optional.empty(), Optional.empty());
        List<Placed> placed = engine.layout(List.of(img), vp, VerticalReference.TOP);
        assertEquals(16, placed.get(0).height(), "frame size, not strip size");
        GlyphLayout.RenderState frame5 = new GlyphLayout.RenderState() {
            public int frame(Placed p) { return 5; }
            public dev.uiforge.core.model.ButtonState.Kind buttonState(Placed p) { return dev.uiforge.core.model.ButtonState.Kind.NORMAL; }
            public String text(Placed p, TextStyle s) { return s.text(); }
        };
        GlyphLayout.Result r = layout.render(placed, CarrierGeometry.bossBar(vp, 0), frame5, "test");
        assertEquals(5, r.requirements().glyphs().iterator().next().frame());
    }

    @Test
    void textGetsAPositionedFontAndKeepsZeroAdvance() {
        Element.Text t = new Element.Text(Common.at("t", Anchor.TOP_CENTER, 0, 20), TextStyle.plain("Hello 42"));
        GlyphLayout.Result r = layout.render(engine.layout(List.of(t), vp, VerticalReference.TOP),
                CarrierGeometry.bossBar(vp, 0), GlyphLayout.RenderState.STATIC, "test");
        assertFalse(r.hasErrors());
        TextFontVariant font = r.requirements().textFonts().iterator().next();
        assertEquals(8, font.height());
        assertEquals(7 - (20 - 3), font.ascent());
        assertEquals("text/am10_h8", font.fontPath());
        assertTrue(r.text().spans().stream().anyMatch(s -> s.text().equals("Hello 42") && s.shadow().isPresent()
                && s.shadow().get().argb() == 0), "shadow disabled by default");
        assertEquals(0, netAdvanceQuarters(r.text(), allocator, images, r.requirements()));
    }

    @Test
    void nonAsciiTextIsReplacedWithWarning() {
        Element.Text t = new Element.Text(Common.at("t", Anchor.TOP_CENTER, 0, 10), TextStyle.plain("Hyvää päivää"));
        GlyphLayout.Result r = layout.render(engine.layout(List.of(t), vp, VerticalReference.TOP),
                CarrierGeometry.bossBar(vp, 0), GlyphLayout.RenderState.STATIC, "test");
        assertTrue(r.diagnostics().stream().anyMatch(d -> d.message().contains("outside the ascii font")));
        assertTrue(r.text().spans().stream().anyMatch(s -> s.text().equals("Hyv?? p?iv??")));
    }

    @Test
    void elementsAboveTheCarrierReachAreErrors() {
        Element.Image img = new Element.Image(Common.at("bg", Anchor.TOP_CENTER, 0, 0), "panel", OptionalInt.empty(),
                OptionalInt.empty(), 1, 1, Optional.empty(), Optional.empty());
        // Action bar origin is at height - 68 = 112; an element at y = 0 is 112 px above it with height 90: unreachable.
        GlyphLayout.Result r = layout.render(engine.layout(List.of(img), vp, VerticalReference.BOTTOM),
                CarrierGeometry.actionBar(vp), GlyphLayout.RenderState.STATIC, "test");
        assertTrue(r.hasErrors());
        assertTrue(r.diagnostics().get(0).message().contains("BOSSBAR"));
    }

    @Test
    void titleCarrierUsesQuarterPixelSpacesAndFourPixelAscents() {
        Element.Image img = new Element.Image(Common.at("bg", Anchor.CENTER, 1, 0), "panel", OptionalInt.empty(),
                OptionalInt.empty(), 1, 1, Optional.empty(), Optional.empty());
        List<Placed> placed = engine.layout(List.of(img), vp, VerticalReference.CENTER);
        GlyphLayout.Result r = layout.render(placed, CarrierGeometry.title(vp), GlyphLayout.RenderState.STATIC, "test");
        GlyphKey key = r.requirements().glyphs().iterator().next();
        assertEquals(23, key.height(), "90 px at 4x = 22.5 glyph px, rounded");
        assertTrue(r.requirements().spaces().stream().anyMatch(q -> Math.abs(q) % 4 != 0),
                "odd screen offsets on a 4x carrier need quarter-unit advances: " + r.requirements().spaces());
        assertTrue(r.diagnostics().stream().anyMatch(d -> d.message().contains("not a multiple of the carrier scale")));
    }

    @Test
    void tintBecomesSpanColour() {
        Element.Image img = new Element.Image(Common.at("bg", Anchor.TOP_CENTER, 0, 10), "panel", OptionalInt.empty(),
                OptionalInt.empty(), 1, 0.5, Optional.of(Rgb.parse("#FF0000")), Optional.empty());
        GlyphLayout.Result r = layout.render(engine.layout(List.of(img), vp, VerticalReference.TOP),
                CarrierGeometry.bossBar(vp, 0), GlyphLayout.RenderState.STATIC, "test");
        Span glyph = r.text().spans().stream().filter(s -> s.font().equals(Fonts.UI)).findFirst().orElseThrow();
        assertEquals(Rgb.parse("#FF0000"), glyph.color());
        assertEquals(50, r.requirements().glyphs().iterator().next().opacityPct());
    }

    @Test
    void tilingPlanCoversEveryRowOnce() {
        for (int src = 1; src <= 700; src += 7) {
            for (int rendered : new int[] {src, src / 2 + 1, src * 2, 255, 256, 1000}) {
                List<Tiling.Tile> tiles = Tiling.plan(src, rendered, 255);
                int rows = 0;
                for (Tiling.Tile t : tiles) {
                    assertEquals(rows, t.srcY0());
                    rows += t.srcH();
                    assertTrue(t.renderedH() >= 1 && t.renderedH() <= 255);
                }
                assertEquals(src, rows, "src " + src + " rendered " + rendered);
                int feasible = Math.min(rendered, src * 255);
                assertEquals(feasible, Tiling.totalRendered(tiles), "src " + src + " rendered " + rendered);
            }
        }
    }

    @Test
    void textFontAdvanceMatchesVanillaAtBaseHeight() {
        TextFontVariant base = new TextFontVariant(7, 8);
        assertEquals(VanillaFontMetrics.INSTANCE.width("Hello, world! @~", false), base.width("Hello, world! @~", false));
        TextFontVariant doubled = new TextFontVariant(7, 16);
        assertEquals(11, doubled.advance('A', false), "(5 visible * 2) + 1");
        assertEquals(12, doubled.advance('A', true));
    }
}
