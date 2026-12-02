package dev.uiforge.core.model;

import java.util.Optional;
import java.util.OptionalInt;

/** Text content and style shared by text elements and button labels. */
public record TextStyle(String text, String font, Rgb color, boolean shadow, Optional<Argb> shadowColor,
                        boolean bold, boolean italic, Align align, OptionalInt maxWidth) {
    public enum Align { LEFT, CENTER, RIGHT }

    public static final String DEFAULT_FONT = "minecraft:default";

    public static TextStyle plain(String text) {
        return new TextStyle(text, DEFAULT_FONT, Rgb.WHITE, false, Optional.empty(), false, false, Align.CENTER,
                OptionalInt.empty());
    }

    /** The shadow colour to put on the component: explicit colour, else transparent when shadows are off. */
    public Optional<Argb> effectiveShadowColor() {
        if (shadowColor.isPresent()) {
            return shadowColor;
        }
        return shadow ? Optional.empty() : Optional.of(Argb.TRANSPARENT);
    }
}
