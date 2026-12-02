package dev.uiforge.core.glyph;

import java.util.ArrayList;
import java.util.List;

/** Splits a tall rendering into tiles that each fit the font atlas. */
public final class Tiling {

    /** One tile: source rows and the glyph height it renders to. */
    public record Tile(int srcY0, int srcH, int renderedH) { }

    private Tiling() {
    }

    /** Sum of the rendered heights of a plan. */
    public static int totalRendered(List<Tile> tiles) {
        int total = 0;
        for (Tile t : tiles) {
            total += t.renderedH();
        }
        return total;
    }

    /**
     * Plans tiles for a frame of {@code frameSrcH} source rows rendered to {@code renderedH} glyph units with at most
     * {@code maxGlyphHeight} per tile. A single tile covering the whole frame is returned when it fits. When a single
     * source row would have to render taller than {@code maxGlyphHeight}, the tiles are clamped and the total rendered
     * height falls short of the request; callers compare {@link #totalRendered} with the request and warn.
     */
    public static List<Tile> plan(int frameSrcH, int renderedH, int maxGlyphHeight) {
        if (renderedH <= maxGlyphHeight) {
            return List.of(new Tile(0, frameSrcH, renderedH));
        }
        double scale = renderedH / (double) frameSrcH;
        int tileSrcH = Math.max(1, (int) Math.floor(maxGlyphHeight / scale));
        List<Tile> out = new ArrayList<>();
        int y = 0;
        int renderedSoFar = 0;
        while (y < frameSrcH) {
            int h = Math.min(tileSrcH, frameSrcH - y);
            boolean last = y + h >= frameSrcH;
            int rendered = last ? renderedH - renderedSoFar : (int) Math.round(h * scale);
            rendered = Math.max(1, Math.min(rendered, maxGlyphHeight));
            out.add(new Tile(y, h, rendered));
            renderedSoFar += rendered;
            y += h;
        }
        return out;
    }
}
