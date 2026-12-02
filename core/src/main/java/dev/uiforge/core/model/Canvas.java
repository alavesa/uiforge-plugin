package dev.uiforge.core.model;

/** Design-time stand-in for the player's GUI-scaled viewport. */
public record Canvas(int width, int height) {
    public static final Canvas DEFAULT = new Canvas(320, 180);

    public Canvas {
        if (width < 1 || height < 1) {
            throw new IllegalArgumentException("canvas must be positive: " + width + "x" + height);
        }
    }
}
