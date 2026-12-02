package dev.uiforge.core.model;

import java.util.List;
import java.util.Optional;

/** A GUI screen ({@code screens/<id>.yml}). */
public record Screen(String id, Optional<String> title, Canvas canvas, Carrier carrier, Optional<Background> background,
                     CursorStart cursorStart, Optional<String> cursorImage, CloseKey closeKey,
                     Optional<SoundRef> openSound, Optional<SoundRef> closeSound, Optional<String> permission,
                     List<Element> elements) {
    public enum CursorStart { CENTER, LAST }

    public enum CloseKey { SWAP_HAND, DROP, NONE }

    public Screen {
        elements = List.copyOf(elements);
    }
}
