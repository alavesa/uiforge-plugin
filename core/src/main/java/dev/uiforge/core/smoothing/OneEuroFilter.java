package dev.uiforge.core.smoothing;

/**
 * The 1€ filter (Casiez, Roussel, Vogel 2012): an adaptive low-pass whose cutoff rises with speed, so slow cursor
 * motion is smooth and fast motion has little lag. One instance per axis; no allocation after construction.
 */
public final class OneEuroFilter {

    private final double minCutoff;
    private final double beta;
    private final double dCutoff;
    private boolean initialised;
    private double lastValue;
    private double lastDerivative;

    public OneEuroFilter(double minCutoff, double beta, double dCutoff) {
        if (minCutoff <= 0 || dCutoff <= 0 || beta < 0) {
            throw new IllegalArgumentException("minCutoff and dCutoff must be > 0, beta >= 0");
        }
        this.minCutoff = minCutoff;
        this.beta = beta;
        this.dCutoff = dCutoff;
    }

    public static double alpha(double cutoff, double dt) {
        double tau = 1.0 / (2 * Math.PI * cutoff);
        return 1.0 / (1.0 + tau / dt);
    }

    /** Filters a new sample taken {@code dt} seconds after the previous one. */
    public double filter(double value, double dt) {
        if (!initialised) {
            initialised = true;
            lastValue = value;
            lastDerivative = 0;
            return value;
        }
        if (dt <= 0) {
            return lastValue;
        }
        double derivative = (value - lastValue) / dt;
        double ad = alpha(dCutoff, dt);
        double dHat = ad * derivative + (1 - ad) * lastDerivative;
        double cutoff = minCutoff + beta * Math.abs(dHat);
        double a = alpha(cutoff, dt);
        double out = a * value + (1 - a) * lastValue;
        lastValue = out;
        lastDerivative = dHat;
        return out;
    }

    public double value() {
        return lastValue;
    }

    public void reset(double value) {
        initialised = true;
        lastValue = value;
        lastDerivative = 0;
    }
}
