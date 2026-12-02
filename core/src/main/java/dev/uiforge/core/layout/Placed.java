package dev.uiforge.core.layout;

import dev.uiforge.core.model.Element;
import java.util.Optional;

/**
 * An element resolved to viewport pixels (origin top-left of the viewport).
 *
 * @param element  the element
 * @param x        left edge
 * @param y        top edge
 * @param width    rendered width
 * @param height   rendered height
 * @param z        effective z (group z added)
 * @param exactX   false when the horizontal position depends on the estimated viewport width
 * @param exactY   false when the vertical position depends on the estimated viewport height
 * @param scale    quantised scale (images and buttons; 1 for text)
 * @param group    id of the innermost enclosing group
 * @param order    document order, used as the tie-breaker after z
 */
public record Placed(Element element, int x, int y, int width, int height, int z, boolean exactX, boolean exactY,
                     double scale, Optional<String> group, int order) {

    public int right() {
        return x + width;
    }

    public int bottom() {
        return y + height;
    }

    public boolean contains(int px, int py) {
        return px >= x && py >= y && px < x + width && py < y + height;
    }

    /** True for elements that react to clicks at runtime (buttons and slots). */
    public boolean interactive() {
        return element instanceof Element.Button || element instanceof Element.Slot;
    }
}
