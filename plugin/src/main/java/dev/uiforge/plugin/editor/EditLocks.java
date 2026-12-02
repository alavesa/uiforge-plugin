package dev.uiforge.plugin.editor;

import dev.uiforge.core.schema.ProjectLayout;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Per-document edit locks shared by the in-game editor and the web editor, so the two cannot overwrite each other.
 * A lock names its holder (player uuid or web session id) and expires after the configured timeout unless refreshed.
 */
public final class EditLocks {

    public record Lock(String holder, String holderDisplay, long expiresAtMillis) { }

    private final Map<String, Lock> locks = new ConcurrentHashMap<>();

    private static String key(ProjectLayout kind, String id) {
        return kind.name() + ":" + id;
    }

    /** Acquires or refreshes; returns the current holder when someone else has it. */
    public synchronized Optional<Lock> tryAcquire(ProjectLayout kind, String id, String holder, String display, long ttlMillis) {
        String k = key(kind, id);
        Lock existing = locks.get(k);
        long now = System.currentTimeMillis();
        if (existing != null && existing.expiresAtMillis() > now && !existing.holder().equals(holder)) {
            return Optional.of(existing);
        }
        locks.put(k, new Lock(holder, display, now + ttlMillis));
        return Optional.empty();
    }

    public synchronized boolean refresh(ProjectLayout kind, String id, String holder, long ttlMillis) {
        Lock existing = locks.get(key(kind, id));
        if (existing == null || !existing.holder().equals(holder)) {
            return false;
        }
        locks.put(key(kind, id), new Lock(holder, existing.holderDisplay(), System.currentTimeMillis() + ttlMillis));
        return true;
    }

    public synchronized void release(ProjectLayout kind, String id, String holder) {
        Lock existing = locks.get(key(kind, id));
        if (existing != null && existing.holder().equals(holder)) {
            locks.remove(key(kind, id));
        }
    }

    public synchronized void releaseAll(String holder) {
        locks.values().removeIf(l -> l.holder().equals(holder));
    }

    public synchronized Optional<Lock> holder(ProjectLayout kind, String id) {
        Lock l = locks.get(key(kind, id));
        if (l == null || l.expiresAtMillis() <= System.currentTimeMillis()) {
            return Optional.empty();
        }
        return Optional.of(l);
    }

    public synchronized Map<String, Lock> all() {
        locks.values().removeIf(l -> l.expiresAtMillis() <= System.currentTimeMillis());
        return Map.copyOf(locks);
    }
}
