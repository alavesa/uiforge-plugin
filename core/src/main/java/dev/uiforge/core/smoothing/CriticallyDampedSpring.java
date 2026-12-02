package dev.uiforge.core.smoothing;

/**
 * Second-order spring that chases a target without overshoot at damping 1 (critically damped). Semi-implicit Euler
 * with a stability clamp, so it behaves at 20 Hz ticks and at render-rate substeps alike. One instance per axis.
 */
public final class CriticallyDampedSpring {

    private final double omega;
    private final double zeta;
    private double position;
    private double velocity;

    /**
     * @param frequencyHz natural frequency; higher follows the target faster (12 Hz settles in ~80 ms)
     * @param damping     1 = critically damped (no overshoot), &lt;1 oscillates, &gt;1 is sluggish
     */
    public CriticallyDampedSpring(double frequencyHz, double damping) {
        if (frequencyHz <= 0 || damping <= 0) {
            throw new IllegalArgumentException("frequency and damping must be > 0");
        }
        this.omega = 2 * Math.PI * frequencyHz;
        this.zeta = damping;
    }

    public void reset(double value) {
        position = value;
        velocity = 0;
    }

    /** Advances the spring by {@code dt} seconds towards {@code target}; returns the new position. */
    public double update(double target, double dt) {
        if (dt <= 0) {
            return position;
        }
        // Substep so that omega * h stays small enough for semi-implicit Euler to remain stable.
        int steps = Math.max(1, (int) Math.ceil(dt * omega / 0.5));
        double h = dt / steps;
        for (int i = 0; i < steps; i++) {
            double accel = omega * omega * (target - position) - 2 * zeta * omega * velocity;
            velocity += accel * h;
            position += velocity * h;
        }
        return position;
    }

    public double position() {
        return position;
    }

    public double velocity() {
        return velocity;
    }
}
