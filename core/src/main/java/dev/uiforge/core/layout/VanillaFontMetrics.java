package dev.uiforge.core.layout;

/**
 * Advance widths of the vanilla {@code ascii.png} glyphs (the only characters the positioned text fonts carry).
 * Widths are the classic bitmap-font values: visible columns + 1. Characters outside the table (non-ASCII) count as
 * 6 px, which is the width of most Latin glyphs and the right default for the {@code ?} they are replaced with.
 */
public final class VanillaFontMetrics implements TextMeasurer {

    public static final VanillaFontMetrics INSTANCE = new VanillaFontMetrics();

    /** Space between the glyph top (y) and the baseline the client uses for bitmap glyph placement. */
    public static final int LINE_HEIGHT = 9;
    public static final int GLYPH_HEIGHT = 8;

    private static final int[] WIDTHS = new int[128];

    static {
        java.util.Arrays.fill(WIDTHS, 6);
        for (char c : "!,.:;i|'".toCharArray()) {
            WIDTHS[c] = 2;
        }
        WIDTHS['l'] = 3;
        WIDTHS['`'] = 3;
        for (char c : " It[]\"*".toCharArray()) {
            WIDTHS[c] = 4;
        }
        for (char c : "fk<>(){}".toCharArray()) {
            WIDTHS[c] = 5;
        }
        WIDTHS['@'] = 7;
        WIDTHS['~'] = 7;
        WIDTHS[0] = 0;
    }

    private VanillaFontMetrics() {
    }

    /** Width of one character (advance). */
    public static int charWidth(int codePoint, boolean bold) {
        int w = codePoint < 128 ? WIDTHS[codePoint] : 6;
        return w == 0 ? 0 : w + (bold ? 1 : 0);
    }

    @Override
    public int width(String text, boolean bold) {
        int total = 0;
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            total += charWidth(cp, bold);
            i += Character.charCount(cp);
        }
        return total;
    }

    @Override
    public int lineHeight() {
        return LINE_HEIGHT;
    }
}
