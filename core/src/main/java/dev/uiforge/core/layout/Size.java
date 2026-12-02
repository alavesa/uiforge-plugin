package dev.uiforge.core.layout;

/** Width and height in GUI pixels. */
public record Size(int width, int height) {
    public static final Size ZERO = new Size(0, 0);
}
