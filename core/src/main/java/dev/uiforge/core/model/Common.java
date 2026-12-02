package dev.uiforge.core.model;

import java.util.Optional;

/** Properties every element has. */
public record Common(String id, Anchor anchor, int x, int y, int z, boolean visible, Optional<String> visibleIf,
                     boolean locked) {
    public static Common at(String id, Anchor anchor, int x, int y) {
        return new Common(id, anchor, x, y, 0, true, Optional.empty(), false);
    }
}
