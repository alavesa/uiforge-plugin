package dev.uiforge.core.model;

import java.util.Optional;

/** Visual overrides for a button state (hover, pressed, disabled). */
public record ButtonState(Optional<String> image, Optional<Rgb> tint, Optional<Rgb> labelColor,
                          Optional<SoundRef> sound, int ticks) {
    public enum Kind { NORMAL, HOVER, PRESSED, DISABLED }

    public static final ButtonState NONE = new ButtonState(Optional.empty(), Optional.empty(), Optional.empty(),
            Optional.empty(), 4);
}
