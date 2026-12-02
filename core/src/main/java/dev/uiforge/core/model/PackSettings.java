package dev.uiforge.core.model;

import java.util.List;

/** The {@code pack:} section of {@code config.yml} that the core pack builder needs. */
public record PackSettings(int maxSizeMb, int maxProviders, int maxGlyphHeight, List<Double> scaleSteps,
                           boolean mergeFonts) {
    public static final PackSettings DEFAULTS = new PackSettings(100, 4000, 255,
            List.of(0.25, 0.5, 0.75, 1.0, 1.5, 2.0, 3.0, 4.0), true);

    public PackSettings {
        scaleSteps = List.copyOf(scaleSteps);
    }
}
