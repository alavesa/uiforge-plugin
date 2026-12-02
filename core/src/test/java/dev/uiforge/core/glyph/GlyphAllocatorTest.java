package dev.uiforge.core.glyph;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import dev.uiforge.core.io.YamlIo;
import dev.uiforge.core.io.YamlToJson;
import dev.uiforge.core.schema.UiForgeSchema;
import java.util.Map;
import org.junit.jupiter.api.Test;

class GlyphAllocatorTest {

    @Test
    void allocationIsStableAcrossSaveAndReload() {
        GlyphAllocator a = new GlyphAllocator(GlyphLock.EMPTY);
        int panel = a.glyph(GlyphKey.of("panel", 90, 90, 0));
        int frame3 = a.glyph(GlyphKey.of("spinner", 16, 14, 3));
        int plusOne = a.space(SpaceDecomposer.px(1));
        int minusOne = a.space(-SpaceDecomposer.px(1));
        assertEquals(Codepoints.FIRST, panel);
        assertEquals(Codepoints.FIRST + 1, frame3);
        assertEquals(Codepoints.FIRST + 2, plusOne);
        assertEquals(Codepoints.FIRST + 3, minusOne);
        assertTrue(a.isDirty());

        GlyphLock lock = a.snapshot();
        assertFalse(a.isDirty());
        JsonObject json = lock.toJson();
        assertTrue(UiForgeSchema.validator().validate(json, "#/$defs/glyphsLockFile").isEmpty(), "lock matches its schema");

        // Round trip through YAML text, then allocate in a different order: nothing moves, new keys append.
        GlyphLock reloaded = GlyphLock.fromJson(YamlToJson.parse(YamlIo.dump(json, "generated")).getAsJsonObject());
        GlyphAllocator b = new GlyphAllocator(reloaded);
        int newKey = b.glyph(GlyphKey.of("logo", 24, 24, 0));
        assertEquals(minusOne, b.space(-SpaceDecomposer.px(1)));
        assertEquals(frame3, b.glyph(GlyphKey.of("spinner", 16, 14, 3)));
        assertEquals(panel, b.glyph(GlyphKey.of("panel", 90, 90, 0)));
        assertEquals(Codepoints.FIRST + 4, newKey);
        assertEquals(5, b.allocatedCount());
    }

    @Test
    void distinctCombinationsGetDistinctCodepoints() {
        GlyphAllocator a = new GlyphAllocator(GlyphLock.EMPTY);
        int base = a.glyph(GlyphKey.of("img", 16, 7, 0));
        assertNotEquals(base, a.glyph(GlyphKey.of("img", 16, 8, 0)), "different ascent");
        assertNotEquals(base, a.glyph(GlyphKey.of("img", 32, 7, 0)), "different height");
        assertNotEquals(base, a.glyph(new GlyphKey("img", 16, 7, 0, 50)), "different opacity");
        assertEquals(base, a.glyph(GlyphKey.of("img", 16, 7, 0)));
    }

    @Test
    void skipsSurrogateGapAndReportsExhaustion() {
        assertEquals(Codepoints.PLANE15_FIRST, Codepoints.next(Codepoints.BMP_LAST));
        assertEquals(Codepoints.PLANE16_FIRST, Codepoints.next(Codepoints.PLANE15_LAST));
        assertEquals(-1, Codepoints.next(Codepoints.LAST));
        assertEquals(6400 + 65534 + 65534, Codepoints.capacity());
        GlyphAllocator nearEnd = new GlyphAllocator(new GlyphLock(Codepoints.LAST, Map.of(), Map.of()));
        assertEquals(Codepoints.LAST, nearEnd.glyph(GlyphKey.of("a", 1, 1, 0)));
        assertThrows(GlyphAllocator.ExhaustedException.class, () -> nearEnd.glyph(GlyphKey.of("b", 1, 1, 0)));
    }

    @Test
    void keysEncodeAndDecode() {
        GlyphKey k = new GlyphKey("panel_bg", 90, -30, 2, 50);
        assertEquals("panel_bg@90@-30#2~50", k.encode());
        assertEquals(k, GlyphKey.decode(k.encode()));
        assertEquals("panel_bg_o50", k.textureName());
        assertEquals("img@8@7#0", GlyphKey.of("img", 8, 7, 0).encode());
        assertEquals(GlyphKey.of("img", 8, 7, 0), GlyphKey.decode("img@8@7#0"));
        assertEquals(100, GlyphKey.opacityPercent(1.0));
        assertEquals(1, GlyphKey.opacityPercent(0.0), "fully transparent still needs a valid glyph");
        assertEquals(50, GlyphKey.opacityPercent(0.5));
        assertThrows(IllegalArgumentException.class, () -> GlyphKey.decode("broken"));
    }

    @Test
    void jsonEscapesCoverSupplementaryPlanes() {
        assertEquals("\\uE000", Codepoints.toJsonEscape(0xE000));
        assertEquals("\\uDB80\\uDC00", Codepoints.toJsonEscape(0xF0000));
        assertEquals(2, Codepoints.toString(0xF0000).length());
    }
}
