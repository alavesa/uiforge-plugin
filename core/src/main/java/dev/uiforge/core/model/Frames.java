package dev.uiforge.core.model;

/** A frame strip: {@code count} equally sized frames stacked in {@code direction}. */
public record Frames(int count, Direction direction) {
    public enum Direction { VERTICAL, HORIZONTAL }

    public static final Frames SINGLE = new Frames(1, Direction.VERTICAL);

    public Frames {
        if (count < 1) {
            throw new IllegalArgumentException("frame count must be >= 1");
        }
    }
}
