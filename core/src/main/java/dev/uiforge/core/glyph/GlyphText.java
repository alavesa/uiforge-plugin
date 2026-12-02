package dev.uiforge.core.glyph;

import java.util.List;

/** A complete carrier payload: an ordered list of spans whose total advance is zero. */
public record GlyphText(List<Span> spans) {
    public static final GlyphText EMPTY = new GlyphText(List.of());

    public GlyphText {
        spans = List.copyOf(spans);
    }

    public boolean isEmpty() {
        return spans.isEmpty();
    }

    /** Total number of characters; the client limit for a boss bar name component is generous but not infinite. */
    public int length() {
        int n = 0;
        for (Span s : spans) {
            n += s.text().length();
        }
        return n;
    }
}
