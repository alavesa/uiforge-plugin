package dev.uiforge.core.layout;

import java.util.List;
import java.util.Optional;

/** Z-aware hit testing over a laid-out list (which is sorted by z then order, so the last hit wins). */
public final class HitTester {

    private HitTester() {
    }

    /** Topmost element under the point, interactive or not. Locked elements are skipped when {@code skipLocked}. */
    public static Optional<Placed> hit(List<Placed> placed, int x, int y, boolean skipLocked) {
        Placed best = null;
        for (Placed p : placed) {
            if (skipLocked && p.element().common().locked()) {
                continue;
            }
            if (p.contains(x, y)) {
                best = p; // list is in drawing order: later = on top
            }
        }
        return Optional.ofNullable(best);
    }

    /** Topmost button or slot under the point (runtime clicks). */
    public static Optional<Placed> hitInteractive(List<Placed> placed, int x, int y) {
        Placed best = null;
        for (Placed p : placed) {
            if (p.interactive() && p.contains(x, y)) {
                best = p;
            }
        }
        return Optional.ofNullable(best);
    }
}
