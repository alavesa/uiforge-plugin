package dev.uiforge.core.model;

import java.util.Locale;

/** Colour with alpha, {@code 0xAARRGGBB}. {@link #TRANSPARENT} is what disables a text shadow. */
public record Argb(int argb) {
    public static final Argb TRANSPARENT = new Argb(0);

    /** Parses {@code #AARRGGBB}. */
    public static Argb parse(String hex) {
        if (hex == null || hex.length() != 9 || hex.charAt(0) != '#') {
            throw new IllegalArgumentException("expected #AARRGGBB, got " + hex);
        }
        return new Argb((int) Long.parseLong(hex.substring(1), 16));
    }

    public String toHex() {
        return String.format(Locale.ROOT, "#%08X", argb);
    }

    public int alpha() {
        return (argb >>> 24) & 0xFF;
    }
}
