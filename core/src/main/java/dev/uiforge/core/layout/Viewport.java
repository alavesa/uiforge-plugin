package dev.uiforge.core.layout;

import dev.uiforge.core.model.Canvas;

/**
 * The player's GUI-scaled screen size as the server believes it to be. {@code calibrated} tells whether the numbers
 * come from a measurement or from configuration defaults; edge-anchored elements are flagged as estimates either way,
 * because a window resize after calibration is invisible to the server.
 */
public record Viewport(int width, int height, boolean calibrated) {

    public Viewport {
        if (width < 1 || height < 1) {
            throw new IllegalArgumentException("viewport must be positive: " + width + "x" + height);
        }
    }

    /** A viewport equal to the design canvas: what the editor simulates when no player is selected. */
    public static Viewport ofCanvas(Canvas canvas) {
        return new Viewport(canvas.width(), canvas.height(), false);
    }

    /** Minecraft never scales below a 320x240 GUI viewport (Window.calculateScale), so this is the smallest real one. */
    public static final Viewport MINIMUM = new Viewport(320, 240, false);

    /**
     * Viewport for a window of {@code pixelWidth}x{@code pixelHeight} at GUI scale {@code guiScale}
     * (0 = auto), replicating Window.calculateScale: the largest scale keeping at least 320x240 GUI pixels.
     */
    public static Viewport forWindow(int pixelWidth, int pixelHeight, int guiScale) {
        int scale = 1;
        while (scale != guiScale && pixelWidth / (scale + 1) >= 320 && pixelHeight / (scale + 1) >= 240) {
            scale++;
        }
        return new Viewport(ceilDiv(pixelWidth, scale), ceilDiv(pixelHeight, scale), true);
    }

    private static int ceilDiv(int a, int b) {
        return (a + b - 1) / b;
    }

    public int centerX() {
        return width / 2;
    }

    public int centerY() {
        return height / 2;
    }
}
