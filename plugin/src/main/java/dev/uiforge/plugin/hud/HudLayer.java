package dev.uiforge.plugin.hud;

import dev.uiforge.core.layout.Viewport;
import dev.uiforge.core.model.Carrier;
import dev.uiforge.core.model.Element;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import org.bukkit.entity.Player;

/**
 * Something that wants a carrier for a player: a HUD file or an open screen. Layers compete by priority; the HUD
 * manager assigns slots each tick (docs/YAML_MODEL.md, "HUD carriers").
 */
public interface HudLayer {

    String id();

    /** Requested carrier (AUTO is resolved from the dominant anchor). */
    Carrier carrier();

    int priority();

    /** Re-render cadence for text; animation frames and state changes re-render regardless. */
    int refreshTicks();

    /** Elements to draw for a viewport (screens prepend a viewport-sized background). */
    List<Element> elements(Viewport viewport);

    /** The canvas-relative source name for diagnostics, e.g. {@code huds/status.yml}. */
    String source();

    /** Whether this layer is shown to the player right now (permission, visible-if, ...). */
    boolean visibleTo(Player player, Predicate<String> expressionTest);

    /** Open screens hide every other boss bar layer so their slot stays at the top. */
    default boolean exclusive() {
        return false;
    }

    /** Button state for an element id (screens track hover/pressed; HUDs have none). */
    default Optional<dev.uiforge.core.model.ButtonState.Kind> buttonState(String elementId) {
        return Optional.empty();
    }

    /** Tick at which this layer started showing to the player, for animation phase. */
    long startTick(Player player);

    /** Anything else that changes the rendering (cursor position, hover); part of the render cache key. */
    default String stateKey() {
        return "";
    }
}
