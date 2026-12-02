package dev.uiforge.core.layout;

import dev.uiforge.core.model.Anchor;
import dev.uiforge.core.model.Carrier;

/**
 * Which screen edge a carrier is anchored to by the client. Positions measured from that edge are exact; positions
 * from the other edges depend on the (estimated) viewport height.
 */
public enum VerticalReference {
    TOP, CENTER, BOTTOM;

    public static VerticalReference of(Carrier carrier) {
        return switch (carrier) {
            case BOSSBAR -> TOP;
            case ACTION_BAR -> BOTTOM;
            case TITLE, SUBTITLE -> CENTER;
            case AUTO -> throw new IllegalArgumentException("resolve AUTO before layout");
        };
    }

    public boolean exactFor(Anchor anchor) {
        return switch (this) {
            case TOP -> anchor.hy() == 0;
            case CENTER -> anchor.hy() == 0.5;
            case BOTTOM -> anchor.hy() == 1;
        };
    }
}
