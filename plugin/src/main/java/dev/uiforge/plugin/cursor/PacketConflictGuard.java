package dev.uiforge.plugin.cursor;

import dev.uiforge.plugin.hud.ConflictGuard;
import java.util.Map;
import java.util.UUID;
import java.util.function.IntSupplier;

/** {@link ConflictGuard} backed by the per-player packet sinks. */
public final class PacketConflictGuard implements ConflictGuard {

    private final Map<UUID, PlayerSink> sinks;
    private final IntSupplier yieldTicks;

    public PacketConflictGuard(Map<UUID, PlayerSink> sinks, IntSupplier yieldTicks) {
        this.sinks = sinks;
        this.yieldTicks = yieldTicks;
    }

    private long windowNanos() {
        return yieldTicks.getAsInt() * 50_000_000L;
    }

    @Override
    public int foreignBossBarsAbove(UUID player) {
        PlayerSink s = sinks.get(player);
        return s == null ? 0 : s.foreignBossBarsAbove();
    }

    @Override
    public boolean actionBarForeign(UUID player) {
        PlayerSink s = sinks.get(player);
        return s != null && s.actionBarForeignWithin(windowNanos());
    }

    @Override
    public boolean titleForeign(UUID player) {
        PlayerSink s = sinks.get(player);
        return s != null && s.titleForeignWithin(windowNanos());
    }
}
