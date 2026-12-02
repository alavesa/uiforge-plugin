package dev.uiforge.core.glyph;

import java.util.Locale;

/**
 * Identity of one generated bitmap glyph: an image (or derived tile image), rendered height in glyph units,
 * ascent, frame index and opacity. Encoded into {@code glyphs.lock.yml} as
 * {@code <image>@<height>@<ascent>#<frame>[~<opacity>]}. The lock key uses the rendered height instead of a scale
 * factor so that two scales rounding to the same height share one glyph.
 */
public record GlyphKey(String image, int height, int ascent, int frame, int opacityPct) implements Comparable<GlyphKey> {

    public GlyphKey {
        if (height < 1) {
            throw new IllegalArgumentException("height must be >= 1");
        }
        if (frame < 0) {
            throw new IllegalArgumentException("frame must be >= 0");
        }
        if (opacityPct < 1 || opacityPct > 100) {
            throw new IllegalArgumentException("opacity must be 1..100 percent");
        }
    }

    public static GlyphKey of(String image, int height, int ascent, int frame) {
        return new GlyphKey(image, height, ascent, frame, 100);
    }

    /** The texture this glyph is cut from: the image itself or its opacity variant. */
    public String textureName() {
        return opacityPct == 100 ? image : image + "_o" + opacityPct;
    }

    /** Provider identity: every glyph with the same texture, height and ascent lives in one provider entry. */
    public record Provider(String texture, int height, int ascent) implements Comparable<Provider> {
        @Override
        public int compareTo(Provider o) {
            int c = texture.compareTo(o.texture);
            if (c != 0) {
                return c;
            }
            c = Integer.compare(height, o.height);
            return c != 0 ? c : Integer.compare(ascent, o.ascent);
        }
    }

    public Provider provider() {
        return new Provider(textureName(), height, ascent);
    }

    public String encode() {
        String base = image + "@" + height + "@" + ascent + "#" + frame;
        return opacityPct == 100 ? base : base + "~" + opacityPct;
    }

    public static GlyphKey decode(String key) {
        try {
            int at1 = key.indexOf('@');
            int at2 = key.indexOf('@', at1 + 1);
            int hash = key.indexOf('#', at2 + 1);
            int tilde = key.indexOf('~', hash + 1);
            String image = key.substring(0, at1);
            int height = Integer.parseInt(key.substring(at1 + 1, at2));
            int ascent = Integer.parseInt(key.substring(at2 + 1, hash));
            int frame = Integer.parseInt(key.substring(hash + 1, tilde < 0 ? key.length() : tilde));
            int opacity = tilde < 0 ? 100 : Integer.parseInt(key.substring(tilde + 1));
            return new GlyphKey(image, height, ascent, frame, opacity);
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("bad glyph key '" + key + "'", e);
        }
    }

    @Override
    public int compareTo(GlyphKey o) {
        return encode().compareTo(o.encode());
    }

    @Override
    public String toString() {
        return encode();
    }

    /** Opacity as the percentage the lock file stores (1..100), from a 0..1 value. */
    public static int opacityPercent(double opacity) {
        int pct = (int) Math.round(Math.max(0, Math.min(1, opacity)) * 100);
        return Math.max(1, pct);
    }

    static String formatScale(double scale) {
        return String.format(Locale.ROOT, "%s", scale);
    }
}
