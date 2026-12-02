package dev.uiforge.core.glyph;

import dev.uiforge.core.model.Argb;
import dev.uiforge.core.model.Rgb;
import java.util.Optional;

/**
 * One run of text with one style, the unit the plugin turns into an Adventure component. Core never depends on
 * Adventure, so this is the whole contract: font id, text, colour, optional shadow colour, bold, italic.
 */
public record Span(String font, String text, Rgb color, Optional<Argb> shadow, boolean bold, boolean italic) {

    /** Glyph runs: white (texture colours preserved) and no shadow. */
    public static Span glyph(String font, String text) {
        return new Span(font, text, Rgb.WHITE, Optional.of(Argb.TRANSPARENT), false, false);
    }

    public static Span glyph(String font, String text, Rgb tint) {
        return new Span(font, text, tint, Optional.of(Argb.TRANSPARENT), false, false);
    }

    public Span withText(String newText) {
        return new Span(font, newText, color, shadow, bold, italic);
    }

    /** True when two spans can be merged into one (same style). */
    public boolean sameStyle(Span o) {
        return font.equals(o.font) && color.equals(o.color) && shadow.equals(o.shadow) && bold == o.bold
                && italic == o.italic;
    }
}
