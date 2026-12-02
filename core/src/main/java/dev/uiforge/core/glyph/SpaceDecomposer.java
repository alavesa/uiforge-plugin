package dev.uiforge.core.glyph;

/**
 * Horizontal movement is a string of space glyphs. The space font carries one glyph per power-of-two advance from
 * 1/4 px to 1024 px, positive and negative; any movement is the binary decomposition of its magnitude in quarter
 * pixels, which is the minimal number of glyphs for that advance set. Units throughout are quarter pixels so the
 * same decomposer serves 1x carriers (whole pixels = multiples of 4) and the 4x title carrier (1 px = 1 unit).
 */
public final class SpaceDecomposer {

    /** Largest exponent: 2^12 quarters = 1024 px. */
    public static final int MAX_EXPONENT = 12;
    /** Largest single movement expressible: 2^13 - 1 quarters (2047.75 px). Larger moves repeat the top advance. */
    public static final int MAX_SINGLE = (1 << (MAX_EXPONENT + 1)) - 1;
    public static final int QUARTERS_PER_PIXEL = 4;

    private SpaceDecomposer() {
    }

    /**
     * Signed quarter-pixel advances (each a power of two) whose sum is {@code quarters}. Empty for zero.
     * Moves beyond {@link #MAX_SINGLE} use additional 1024 px glyphs.
     */
    public static int[] decompose(int quarters) {
        if (quarters == 0) {
            return new int[0];
        }
        int sign = quarters < 0 ? -1 : 1;
        long magnitude = Math.abs((long) quarters);
        int top = 1 << MAX_EXPONENT;
        int extra = (int) (magnitude / (top * 2L)) * 2;
        long rest = magnitude - (long) extra * top;
        int count = extra + Long.bitCount(rest);
        int[] out = new int[count];
        int i = 0;
        for (; i < extra; i++) {
            out[i] = sign * top;
        }
        for (int bit = MAX_EXPONENT; bit >= 0; bit--) {
            if ((rest & (1L << bit)) != 0) {
                out[i++] = sign * (1 << bit);
            }
        }
        return out;
    }

    /** Whole pixels to quarters. */
    public static int px(int pixels) {
        return pixels * QUARTERS_PER_PIXEL;
    }

    /** Quarter units of one advance as the lock-file key: "1", "-0.5", "1024". */
    public static String key(int quarters) {
        int whole = quarters / QUARTERS_PER_PIXEL;
        int frac = Math.abs(quarters % QUARTERS_PER_PIXEL);
        String sign = quarters < 0 && whole == 0 ? "-" : "";
        return switch (frac) {
            case 0 -> Integer.toString(whole);
            case 1 -> sign + whole + ".25";
            case 2 -> sign + whole + ".5";
            default -> sign + whole + ".75";
        };
    }

    /** Parses a lock-file key back to quarters. */
    public static int parseKey(String key) {
        boolean negative = key.startsWith("-");
        String s = negative ? key.substring(1) : key;
        int dot = s.indexOf('.');
        int whole = Integer.parseInt(dot < 0 ? s : s.substring(0, dot));
        int frac = 0;
        if (dot >= 0) {
            frac = switch (s.substring(dot + 1)) {
                case "25" -> 1;
                case "5" -> 2;
                case "75" -> 3;
                default -> throw new IllegalArgumentException("bad space key " + key);
            };
        }
        int q = whole * QUARTERS_PER_PIXEL + frac;
        return negative ? -q : q;
    }

    /** Advance value for the font JSON (pixels, possibly fractional). */
    public static double advancePixels(int quarters) {
        return quarters / (double) QUARTERS_PER_PIXEL;
    }
}
