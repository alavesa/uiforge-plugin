package dev.uiforge.plugin.cursor;

import dev.uiforge.nms.PacketSink;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.DoubleAdder;

/**
 * Per-player packet state, written on the network thread and read on the main thread. Always attached (for the
 * conflict watch); the cursor part is armed by a session.
 */
public final class PlayerSink implements PacketSink {

    // --- cursor (armed by a session) ---------------------------------------------------------------------------
    private volatile boolean armed;
    private volatile boolean swallowRotation;
    private volatile boolean stripSneak;
    private volatile boolean initialised;
    private volatile float lastYaw;
    private volatile float lastPitch;
    private volatile float centerYaw;
    private volatile float centerPitch;
    private final DoubleAdder yawDelta = new DoubleAdder();
    private final DoubleAdder pitchDelta = new DoubleAdder();
    private final AtomicLong rotationPackets = new AtomicLong();
    private final AtomicLong firstPacketNanos = new AtomicLong();
    private final AtomicLong lastPacketNanos = new AtomicLong();
    private volatile double maxDeviation;
    private volatile boolean sneaking;
    private volatile int awaitingTeleport;
    private volatile long correctionSentNanos;
    private final AtomicLong acceptRttNanosTotal = new AtomicLong();
    private final AtomicInteger acceptCount = new AtomicInteger();

    // --- conflict watch (always on) -----------------------------------------------------------------------------
    private final Map<UUID, Boolean> bossBars = new LinkedHashMap<>();
    private final AtomicInteger pendingOwnBossAdds = new AtomicInteger();
    private final AtomicInteger pendingOwnActionBars = new AtomicInteger();
    private final AtomicInteger pendingOwnTitles = new AtomicInteger();
    private volatile long lastForeignActionBarNanos = Long.MIN_VALUE / 2;
    private volatile long lastForeignTitleNanos = Long.MIN_VALUE / 2;

    /** Arms the cursor part. {@code swallow} = consume rotation packets (RECENTER, CAMERA_PIN). */
    public void arm(float yaw, float pitch, boolean swallow, boolean strip) {
        centerYaw = yaw;
        centerPitch = pitch;
        lastYaw = yaw;
        lastPitch = pitch;
        initialised = true;
        yawDelta.reset();
        pitchDelta.reset();
        rotationPackets.set(0);
        firstPacketNanos.set(0);
        acceptRttNanosTotal.set(0);
        acceptCount.set(0);
        maxDeviation = 0;
        awaitingTeleport = 0;
        swallowRotation = swallow;
        stripSneak = strip;
        armed = true;
    }

    public void disarm() {
        armed = false;
        swallowRotation = false;
        stripSneak = false;
        sneaking = false;
        awaitingTeleport = 0;
    }

    public boolean isArmed() {
        return armed;
    }

    @Override
    public boolean onRotation(float yaw, float pitch, boolean hasPosition) {
        if (!armed) {
            return false;
        }
        long now = System.nanoTime();
        if (!initialised) {
            lastYaw = yaw;
            lastPitch = pitch;
            initialised = true;
        } else {
            yawDelta.add(CursorMath.wrapDegrees(yaw - lastYaw));
            pitchDelta.add(pitch - lastPitch);
            lastYaw = yaw;
            lastPitch = pitch;
        }
        double deviation = Math.max(Math.abs(CursorMath.wrapDegrees(yaw - centerYaw)), Math.abs(pitch - centerPitch));
        if (deviation > maxDeviation) {
            maxDeviation = deviation;
        }
        rotationPackets.incrementAndGet();
        firstPacketNanos.compareAndSet(0, now);
        lastPacketNanos.set(now);
        return swallowRotation;
    }

    @Override
    public boolean onInput(boolean forward, boolean backward, boolean left, boolean right, boolean jump, boolean shift, boolean sprint) {
        if (!armed) {
            return false;
        }
        sneaking = shift;
        return stripSneak;
    }

    @Override
    public boolean onAcceptTeleport(int id) {
        if (id != awaitingTeleport) {
            return false;
        }
        // The client is now at the centre orientation; packets from here on are relative to it.
        lastYaw = centerYaw;
        lastPitch = centerPitch;
        awaitingTeleport = 0;
        long rtt = System.nanoTime() - correctionSentNanos;
        acceptRttNanosTotal.addAndGet(rtt);
        acceptCount.incrementAndGet();
        return true;
    }

    /** Marks a correction as sent; {@link #onAcceptTeleport} closes it. */
    public void correctionSent(int id) {
        awaitingTeleport = id;
        correctionSentNanos = System.nanoTime();
    }

    public boolean awaitingCorrection() {
        return awaitingTeleport != 0;
    }

    /** How far the client has drifted from the centre since the last correction (degrees, by the last packet). */
    public double currentDeviation() {
        return Math.max(Math.abs(CursorMath.wrapDegrees(lastYaw - centerYaw)), Math.abs(lastPitch - centerPitch));
    }

    /** Consumes accumulated deltas (degrees). */
    public double drainYaw() {
        return yawDelta.sumThenReset();
    }

    public double drainPitch() {
        return pitchDelta.sumThenReset();
    }

    public boolean sneaking() {
        return sneaking;
    }

    public long rotationPackets() {
        return rotationPackets.get();
    }

    public double maxDeviation() {
        return maxDeviation;
    }

    public void resetMaxDeviation() {
        maxDeviation = 0;
    }

    /** Average rotation packet rate since arming, in Hz (0 when fewer than two packets). */
    public double packetRateHz() {
        long first = firstPacketNanos.get();
        long last = lastPacketNanos.get();
        long n = rotationPackets.get();
        if (first == 0 || last <= first || n < 2) {
            return 0;
        }
        return (n - 1) / ((last - first) / 1e9);
    }

    public double averageAcceptRttMillis() {
        int n = acceptCount.get();
        return n == 0 ? Double.NaN : acceptRttNanosTotal.get() / 1e6 / n;
    }

    public int acceptCount() {
        return acceptCount.get();
    }

    public long nanosSinceLastPacket() {
        long last = lastPacketNanos.get();
        return last == 0 ? Long.MAX_VALUE : System.nanoTime() - last;
    }

    // --- conflict watch ------------------------------------------------------------------------------------------

    public void expectOwnBossBarAdd() {
        pendingOwnBossAdds.incrementAndGet();
    }

    public void expectOwnActionBar() {
        pendingOwnActionBars.incrementAndGet();
    }

    public void expectOwnTitle() {
        pendingOwnTitles.incrementAndGet();
    }

    @Override
    public void onBossBarWritten(UUID barId, BossOp op) {
        synchronized (bossBars) {
            switch (op) {
                case ADD -> {
                    boolean ours = pendingOwnBossAdds.getAndUpdate(n -> n > 0 ? n - 1 : 0) > 0;
                    bossBars.put(barId, ours);
                }
                case REMOVE -> bossBars.remove(barId);
                case UPDATE -> { }
            }
        }
    }

    @Override
    public void onActionBarWritten() {
        if (pendingOwnActionBars.getAndUpdate(n -> n > 0 ? n - 1 : 0) == 0) {
            lastForeignActionBarNanos = System.nanoTime();
        }
    }

    @Override
    public void onTitleWritten() {
        if (pendingOwnTitles.getAndUpdate(n -> n > 0 ? n - 1 : 0) == 0) {
            lastForeignTitleNanos = System.nanoTime();
        }
    }

    /** Foreign boss bars inserted before our first one (they push ours down by 19 px each). */
    public int foreignBossBarsAbove() {
        synchronized (bossBars) {
            int foreign = 0;
            for (Boolean ours : bossBars.values()) {
                if (ours) {
                    return foreign;
                }
                foreign++;
            }
            return foreign;
        }
    }

    public boolean actionBarForeignWithin(long nanos) {
        return System.nanoTime() - lastForeignActionBarNanos < nanos;
    }

    public boolean titleForeignWithin(long nanos) {
        return System.nanoTime() - lastForeignTitleNanos < nanos;
    }
}
