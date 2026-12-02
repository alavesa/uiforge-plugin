package dev.uiforge.core.glyph;

import dev.uiforge.core.Brand;

/** Resource ids of the generated fonts. */
public final class Fonts {
    public static final String UI = Brand.key("ui");
    public static final String SPACE = Brand.key("space");

    private Fonts() {
    }

    /** Positioned-text font (vanilla ascii glyphs at a given ascent and height). */
    public static String text(TextFontVariant v) {
        return Brand.key(v.fontPath());
    }
}
