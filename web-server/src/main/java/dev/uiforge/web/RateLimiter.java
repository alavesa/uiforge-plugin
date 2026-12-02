package dev.uiforge.web;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Token-bucket limiter keyed by an arbitrary string (remote address, session id). Thread-safe. */
public final class RateLimiter {

    private static final class Bucket {
        double tokens;
        long lastNanos;
    }

    private final double perMinute;
    private final double burst;
    private final Map<String, Bucket> buckets = new ConcurrentHashMap<>();

    public RateLimiter(int perMinute) {
        this.perMinute = perMinute;
        this.burst = Math.max(1, perMinute / 6.0); // ten seconds' worth at once
    }

    /** Consumes one token for {@code key}; false when the caller must be refused. */
    public boolean tryAcquire(String key) {
        long now = System.nanoTime();
        Bucket b = buckets.computeIfAbsent(key, k -> {
            Bucket nb = new Bucket();
            nb.tokens = burst;
            nb.lastNanos = now;
            return nb;
        });
        synchronized (b) {
            double refill = (now - b.lastNanos) / 60e9 * perMinute;
            b.tokens = Math.min(burst, b.tokens + refill);
            b.lastNanos = now;
            if (b.tokens < 1) {
                return false;
            }
            b.tokens -= 1;
            return true;
        }
    }

    /** Drops idle buckets (call occasionally). */
    public void sweep(long idleNanos) {
        long now = System.nanoTime();
        buckets.values().removeIf(b -> now - b.lastNanos > idleNanos);
    }

    public int size() {
        return buckets.size();
    }
}
