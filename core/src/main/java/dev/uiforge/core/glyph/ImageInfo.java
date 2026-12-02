package dev.uiforge.core.glyph;

import dev.uiforge.core.model.Frames;

/**
 * Decoded image data the layout needs: dimensions, frame geometry and per-region visible widths (the client derives
 * a bitmap glyph's advance from the last column with alpha, so the pen must move back by exactly that).
 */
public final class ImageInfo {

    private final String key;
    private final int width;
    private final int height;
    private final Frames frames;
    private final int[] argb;

    public ImageInfo(String key, int width, int height, Frames frames, int[] argb) {
        if (argb.length != width * height) {
            throw new IllegalArgumentException("pixel count mismatch");
        }
        this.key = key;
        this.width = width;
        this.height = height;
        this.frames = frames;
        this.argb = argb.clone();
    }

    public String key() {
        return key;
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    public Frames frames() {
        return frames;
    }

    public int frameWidth() {
        return frames.direction() == Frames.Direction.HORIZONTAL ? width / frames.count() : width;
    }

    public int frameHeight() {
        return frames.direction() == Frames.Direction.VERTICAL ? height / frames.count() : height;
    }

    /** True when the PNG divides evenly into its declared frames. */
    public boolean framesDivideEvenly() {
        return frames.direction() == Frames.Direction.VERTICAL ? height % frames.count() == 0 : width % frames.count() == 0;
    }

    public int argb(int x, int y) {
        return argb[y * width + x];
    }

    /** Pixel origin of a frame within the image. */
    public int frameX(int frame) {
        return frames.direction() == Frames.Direction.HORIZONTAL ? frame * frameWidth() : 0;
    }

    public int frameY(int frame) {
        return frames.direction() == Frames.Direction.VERTICAL ? frame * frameHeight() : 0;
    }

    /**
     * Columns up to and including the last one with any alpha, for the rows {@code [rowFrom, rowFrom + rows)} of
     * a frame. The client's formula: a pixel counts when its alpha is non-zero.
     */
    public int visibleWidth(int frame, int rowFrom, int rows) {
        int x0 = frameX(frame);
        int y0 = frameY(frame) + rowFrom;
        int fw = frameWidth();
        for (int x = fw - 1; x >= 0; x--) {
            for (int y = 0; y < rows; y++) {
                if (((argb[(y0 + y) * width + x0 + x] >>> 24) & 0xFF) != 0) {
                    return x + 1;
                }
            }
        }
        return 0;
    }

    public int visibleWidth(int frame) {
        return visibleWidth(frame, 0, frameHeight());
    }

    /** Raw pixels (copy). */
    public int[] pixels() {
        return argb.clone();
    }
}
