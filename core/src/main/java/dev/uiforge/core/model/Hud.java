package dev.uiforge.core.model;

import java.util.List;
import java.util.Optional;

/** A HUD layer ({@code huds/<id>.yml}). */
public record Hud(String id, Carrier carrier, int priority, int refreshTicks, Optional<String> visibleIf,
                  Optional<String> permission, Canvas canvas, List<Element> elements) {
    public Hud {
        elements = List.copyOf(elements);
    }
}
