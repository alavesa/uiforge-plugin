package dev.uiforge.core.model;

/**
 * Where an element attaches to its parent (canvas, viewport or group). {@code hx}/{@code hy} are the fractions of
 * the parent's width/height where the anchor point lies, and the same fractions of the element's own size are
 * subtracted so that the element's matching corner/edge/centre sits on the anchor point.
 */
public enum Anchor {
    TOP_LEFT(0, 0), TOP_CENTER(0.5, 0), TOP_RIGHT(1, 0),
    CENTER_LEFT(0, 0.5), CENTER(0.5, 0.5), CENTER_RIGHT(1, 0.5),
    BOTTOM_LEFT(0, 1), BOTTOM_CENTER(0.5, 1), BOTTOM_RIGHT(1, 1);

    private final double hx;
    private final double hy;

    Anchor(double hx, double hy) {
        this.hx = hx;
        this.hy = hy;
    }

    public double hx() {
        return hx;
    }

    public double hy() {
        return hy;
    }

    /** True when the horizontal position does not depend on the viewport width (text carriers are centred). */
    public boolean horizontallyExact() {
        return hx == 0.5;
    }
}
