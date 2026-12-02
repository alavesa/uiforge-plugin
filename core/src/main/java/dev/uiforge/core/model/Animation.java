package dev.uiforge.core.model;

/** Frame-strip animation parameters. */
public record Animation(int ticksPerFrame, boolean loop, int startFrame) {
    public Animation {
        if (ticksPerFrame < 1) {
            throw new IllegalArgumentException("ticks-per-frame must be >= 1");
        }
        if (startFrame < 0) {
            throw new IllegalArgumentException("start-frame must be >= 0");
        }
    }

    /** Frame shown at {@code tick} ticks after the animation started, for a strip of {@code frameCount} frames. */
    public int frameAt(long tick, int frameCount) {
        if (frameCount <= 1) {
            return 0;
        }
        long step = tick / ticksPerFrame + startFrame;
        if (loop) {
            return (int) (step % frameCount);
        }
        return (int) Math.min(step, frameCount - 1L);
    }
}
