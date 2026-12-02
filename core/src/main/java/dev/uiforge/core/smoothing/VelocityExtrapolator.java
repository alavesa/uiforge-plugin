package dev.uiforge.core.smoothing;

/**
 * Predicts where a 20 Hz input will be a fraction of a tick ahead from its last two samples, so the cursor drawn this
 * tick does not lag the hand. Prediction is clamped to {@code maxStep} to avoid flying off on packet hiccups.
 */
public final class VelocityExtrapolator {

    private final double maxStep;
    private double last;
    private double velocity;
    private boolean initialised;

    /** @param maxStep largest predicted displacement per call, in the same unit as the samples */
    public VelocityExtrapolator(double maxStep) {
        this.maxStep = maxStep;
    }

    /** Records a sample taken {@code dt} seconds after the previous one. */
    public void sample(double value, double dt) {
        if (!initialised || dt <= 0) {
            initialised = true;
            velocity = 0;
        } else {
            velocity = (value - last) / dt;
        }
        last = value;
    }

    /** Predicted value {@code aheadSeconds} after the last sample. */
    public double predict(double aheadSeconds) {
        double step = velocity * aheadSeconds;
        if (step > maxStep) {
            step = maxStep;
        } else if (step < -maxStep) {
            step = -maxStep;
        }
        return last + step;
    }

    public void reset(double value) {
        initialised = true;
        last = value;
        velocity = 0;
    }
}
