package dev.uiforge.core.smoothing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class SmoothingTest {

    private static final double TICK = 0.05;

    @Test
    void oneEuroFollowsStepsAndSmoothsJitter() {
        OneEuroFilter f = new OneEuroFilter(1.0, 0.05, 1.0);
        assertEquals(0, f.filter(0, TICK));
        double v = 0;
        for (int i = 0; i < 40; i++) {
            v = f.filter(100, TICK);
        }
        assertTrue(v > 99, "converges within 2 s: " + v);
        // jitter around 100 of +-3 is attenuated
        double maxDev = 0;
        for (int i = 0; i < 100; i++) {
            double out = f.filter(100 + ((i % 2 == 0) ? 3 : -3), TICK);
            maxDev = Math.max(maxDev, Math.abs(out - 100));
        }
        assertTrue(maxDev < 1.5, "jitter attenuated to " + maxDev);
        // a fast sweep lags little: after 5 ticks of +20/tick the filter is within 25 of the input
        double input = 100;
        double out = 0;
        for (int i = 0; i < 5; i++) {
            input += 20;
            out = f.filter(input, TICK);
        }
        assertTrue(input - out < 25, "lag " + (input - out));
    }

    @Test
    void criticallyDampedSpringDoesNotOvershoot() {
        CriticallyDampedSpring s = new CriticallyDampedSpring(12, 1.0);
        s.reset(0);
        double max = 0;
        double v = 0;
        for (int i = 0; i < 60; i++) {
            v = s.update(100, TICK);
            max = Math.max(max, v);
        }
        assertTrue(max <= 100.0001, "overshoot to " + max);
        assertTrue(v > 99.9, "settled at " + v);
        CriticallyDampedSpring under = new CriticallyDampedSpring(12, 0.3);
        under.reset(0);
        double umax = 0;
        for (int i = 0; i < 60; i++) {
            umax = Math.max(umax, under.update(100, TICK));
        }
        assertTrue(umax > 100.5, "underdamped overshoots");
    }

    @Test
    void springIsStableWithLargeTimeSteps() {
        CriticallyDampedSpring s = new CriticallyDampedSpring(30, 1.0);
        s.reset(0);
        for (int i = 0; i < 20; i++) {
            double v = s.update(10, 0.5);
            assertTrue(Double.isFinite(v) && v <= 10.001 && v >= 0, "unstable: " + v);
        }
        assertTrue(Math.abs(s.position() - 10) < 0.01);
    }

    @Test
    void extrapolatorPredictsAndClamps() {
        VelocityExtrapolator e = new VelocityExtrapolator(10);
        e.sample(0, TICK);
        e.sample(5, TICK);
        assertEquals(10, e.predict(TICK), 1e-9, "velocity 100/s, one tick ahead");
        assertEquals(7.5, e.predict(TICK / 2), 1e-9);
        e.sample(100, TICK);
        assertEquals(110, e.predict(TICK), 1e-9, "clamped to maxStep");
        e.reset(3);
        assertEquals(3, e.predict(TICK));
    }
}
