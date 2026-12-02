package dev.uiforge.core.glyph;

/**
 * A derived image: rows {@code [srcY0, srcY0 + srcH)} of every frame of {@code image}, restacked as a vertical strip.
 * Used when a rendering is taller than the font atlas allows (255 glyph px).
 */
public record TileRef(String image, int srcY0, int srcH) implements Comparable<TileRef> {

    public String derivedKey() {
        return image + "__t" + srcY0 + "_" + srcH;
    }

    @Override
    public int compareTo(TileRef o) {
        return derivedKey().compareTo(o.derivedKey());
    }
}
