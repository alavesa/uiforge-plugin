package dev.uiforge.core.layout;

import java.util.List;

/** Quantises element scales to the configured steps so that few glyph variants are generated. */
public record ScaleSteps(List<Double> steps) {

    public static final ScaleSteps DEFAULT = new ScaleSteps(List.of(0.25, 0.5, 0.75, 1.0, 1.5, 2.0, 3.0, 4.0));

    public ScaleSteps {
        if (steps.isEmpty()) {
            throw new IllegalArgumentException("at least one scale step is required");
        }
        for (double s : steps) {
            if (!(s > 0)) {
                throw new IllegalArgumentException("scale steps must be positive: " + steps);
            }
        }
        steps = steps.stream().sorted().distinct().toList();
    }

    /** Nearest step; ties go to the smaller step. */
    public double quantize(double scale) {
        double best = steps.get(0);
        double bestDistance = Math.abs(scale - best);
        for (double s : steps) {
            double d = Math.abs(scale - s);
            if (d < bestDistance - 1e-9) {
                best = s;
                bestDistance = d;
            }
        }
        return best;
    }
}
