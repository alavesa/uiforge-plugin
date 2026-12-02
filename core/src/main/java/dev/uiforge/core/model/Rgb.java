package dev.uiforge.core.model;

import java.util.Locale;

/** Opaque colour, {@code 0xRRGGBB}. */
public record Rgb(int rgb) {
    public static final Rgb WHITE = new Rgb(0xFFFFFF);
    public static final Rgb BLACK = new Rgb(0x000000);

    public Rgb {
        rgb &= 0xFFFFFF;
    }

    /** Parses {@code #RRGGBB}. */
    public static Rgb parse(String hex) {
        if (hex == null || hex.length() != 7 || hex.charAt(0) != '#') {
            throw new IllegalArgumentException("expected #RRGGBB, got " + hex);
        }
        return new Rgb(Integer.parseInt(hex.substring(1), 16));
    }

    public String toHex() {
        return String.format(Locale.ROOT, "#%06X", rgb);
    }

    public int red() {
        return (rgb >> 16) & 0xFF;
    }

    public int green() {
        return (rgb >> 8) & 0xFF;
    }

    public int blue() {
        return rgb & 0xFF;
    }
}
