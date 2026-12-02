package dev.uiforge.core.model;

import java.util.Optional;

/** Screen background. */
public record Background(Optional<String> image, Optional<Argb> color, boolean opaque) {
}
