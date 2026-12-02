package dev.uiforge.core.glyph;

/**
 * A copy of the vanilla ascii bitmap font with a chosen ascent and height, which is how positioned text gets a
 * vertical offset and an integer scale. {@code height} is a multiple of 8 for crisp pixels.
 */
public record TextFontVariant(int ascent, int height) implements Comparable<TextFontVariant> {

    public static final int BASE_HEIGHT = 8;

    public TextFontVariant {
        if (height < 1 || height % BASE_HEIGHT != 0) {
            throw new IllegalArgumentException("text height must be a positive multiple of 8, was " + height);
        }
        if (ascent > height) {
            throw new IllegalArgumentException("ascent " + ascent + " higher than height " + height);
        }
    }

    public int scale() {
        return height / BASE_HEIGHT;
    }

    /** Font path (without namespace): {@code text/a7_h8}, negative ascents use {@code m}. */
    public String fontPath() {
        String a = ascent < 0 ? "m" + (-ascent) : Integer.toString(ascent);
        return "text/a" + a + "_h" + height;
    }

    /** Advance of one character at this height: (int)(0.5 + visibleWidth * height / 8) + 1, plus 1 when bold. */
    public int advance(int codePoint, boolean bold) {
        int base = dev.uiforge.core.layout.VanillaFontMetrics.charWidth(codePoint, false);
        if (base == 0) {
            return 0;
        }
        int visible = base - 1;
        return (int) (0.5 + visible * height / (double) BASE_HEIGHT) + 1 + (bold ? 1 : 0);
    }

    public int width(String text, boolean bold) {
        int total = 0;
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            total += advance(cp, bold);
            i += Character.charCount(cp);
        }
        return total;
    }

    @Override
    public int compareTo(TextFontVariant o) {
        int c = Integer.compare(height, o.height);
        return c != 0 ? c : Integer.compare(ascent, o.ascent);
    }
}
