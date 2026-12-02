package dev.uiforge.plugin.scheduler;

import java.util.concurrent.atomic.AtomicLong;
import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;

/** Bukkit scheduler implementation (also works on Paper's global region on non-Folia servers). */
public final class BukkitSchedulerAdapter implements Scheduler {

    private final Plugin plugin;
    private final AtomicLong tick = new AtomicLong();
    private BukkitTask ticker;

    public BukkitSchedulerAdapter(Plugin plugin) {
        this.plugin = plugin;
    }

    /** Starts the tick counter; call from onEnable. */
    public void start() {
        ticker = Bukkit.getScheduler().runTaskTimer(plugin, tick::incrementAndGet, 1L, 1L);
    }

    public void stop() {
        if (ticker != null) {
            ticker.cancel();
        }
        Bukkit.getScheduler().cancelTasks(plugin);
    }

    @Override
    public void runMain(Runnable task) {
        if (Bukkit.isPrimaryThread()) {
            task.run();
        } else {
            Bukkit.getScheduler().runTask(plugin, task);
        }
    }

    @Override
    public Task runLater(Runnable task, long delayTicks) {
        BukkitTask t = Bukkit.getScheduler().runTaskLater(plugin, task, Math.max(0, delayTicks));
        return t::cancel;
    }

    @Override
    public Task repeat(Runnable task, long delayTicks, long periodTicks) {
        BukkitTask t = Bukkit.getScheduler().runTaskTimer(plugin, task, Math.max(0, delayTicks), Math.max(1, periodTicks));
        return t::cancel;
    }

    @Override
    public void runAsync(Runnable task) {
        Bukkit.getScheduler().runTaskAsynchronously(plugin, task);
    }

    @Override
    public boolean isMainThread() {
        return Bukkit.isPrimaryThread();
    }

    @Override
    public long currentTick() {
        return tick.get();
    }
}
