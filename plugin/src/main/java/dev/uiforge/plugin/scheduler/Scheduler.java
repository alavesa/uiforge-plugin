package dev.uiforge.plugin.scheduler;

/** Scheduler abstraction (docs/adr/0009-scheduler-and-folia.md). Ticks are server ticks (50 ms). */
public interface Scheduler {

    interface Task {
        void cancel();
    }

    /** Runs on the main thread, now if already there, else next tick. */
    void runMain(Runnable task);

    Task runLater(Runnable task, long delayTicks);

    Task repeat(Runnable task, long delayTicks, long periodTicks);

    void runAsync(Runnable task);

    boolean isMainThread();

    /** Current server tick counter (monotonic, starts at 0 when the plugin enables). */
    long currentTick();
}
