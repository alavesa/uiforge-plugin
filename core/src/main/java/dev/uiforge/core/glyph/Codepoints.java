package dev.uiforge.core.glyph;

/**
 * Private-use code points for generated glyphs: the BMP Private Use Area (U+E000..U+F8FF, 6400 slots), then plane
 * 15 (U+F0000..U+FFFFD) and plane 16 (U+100000..U+10FFFD). Surrogates and non-characters are never produced.
 */
public final class Codepoints {

    public static final int FIRST = 0xE000;
    public static final int BMP_LAST = 0xF8FF;
    public static final int PLANE15_FIRST = 0xF0000;
    public static final int PLANE15_LAST = 0xFFFFD;
    public static final int PLANE16_FIRST = 0x100000;
    public static final int LAST = 0x10FFFD;

    private Codepoints() {
    }

    /** The code point after {@code cp} inside the allowed ranges, or -1 when exhausted. */
    public static int next(int cp) {
        int n = cp + 1;
        if (n < FIRST) {
            return FIRST;
        }
        if (n <= BMP_LAST) {
            return n;
        }
        if (n < PLANE15_FIRST) {
            return PLANE15_FIRST;
        }
        if (n <= PLANE15_LAST) {
            return n;
        }
        if (n < PLANE16_FIRST) {
            return PLANE16_FIRST;
        }
        if (n <= LAST) {
            return n;
        }
        return -1;
    }

    public static boolean isAllowed(int cp) {
        return (cp >= FIRST && cp <= BMP_LAST) || (cp >= PLANE15_FIRST && cp <= PLANE15_LAST)
                || (cp >= PLANE16_FIRST && cp <= LAST);
    }

    /** Total number of allocatable code points. */
    public static int capacity() {
        return (BMP_LAST - FIRST + 1) + (PLANE15_LAST - PLANE15_FIRST + 1) + (LAST - PLANE16_FIRST + 1);
    }

    /** The code point as a Java string (one or two chars). */
    public static String toString(int cp) {
        return new String(Character.toChars(cp));
    }

    /** JSON escape of the code point for font files: {@code \\uXXXX} or a surrogate pair. Keeps the files ASCII. */
    public static String toJsonEscape(int cp) {
        StringBuilder sb = new StringBuilder();
        for (char c : Character.toChars(cp)) {
            sb.append(String.format(java.util.Locale.ROOT, "\\u%04X", (int) c));
        }
        return sb.toString();
    }
}
