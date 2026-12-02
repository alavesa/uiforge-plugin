package dev.uiforge.plugin.cursor;

import dev.uiforge.plugin.scheduler.Scheduler;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.logging.Logger;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.entity.Player;

/**
 * {@code /uiforge lab}: measures what the server can measure about each camera strategy and prints it.
 *
 * <ol>
 *   <li>RECENTER for N seconds: rotation packets per second, corrections sent, mean correction round trip (ms),
 *       largest camera deviation from centre between corrections (degrees: the jitter a translucent screen shows).</li>
 *   <li>CAMERA_PIN for N seconds: packets per second (0 would mean rotation input is lost while pinned), then a
 *       click test: the player is asked to left-click and the lab records whether the click arrived.</li>
 * </ol>
 * The recommendation is RECENTER unless the pin phase kept the packet rate and received the click. Visual stillness
 * of the pinned camera cannot be measured server-side and is left to the operator's eyes (VERIFY V4).
 */
public final class CursorLab {

    public record Result(double recenterHz, int corrections, double rttMs, double maxDeviation, double pinHz,
                         boolean pinClick, String recommendation, long packetsRecenter, long packetsPin) {
        public List<String> lines() {
            List<String> out = new ArrayList<>();
            out.add(String.format(Locale.ROOT, "RECENTER: %.1f rotation packets/s (%d packets), %d corrections, mean accept round trip %s, max deviation %.2f deg",
                    recenterHz, packetsRecenter, corrections, Double.isNaN(rttMs) ? "n/a" : String.format(Locale.ROOT, "%.0f ms", rttMs), maxDeviation));
            out.add(String.format(Locale.ROOT, "CAMERA_PIN: %.1f rotation packets/s (%d packets), click received: %s", pinHz, packetsPin, pinClick ? "yes" : "NO"));
            out.add("Recommendation: " + recommendation);
            return out;
        }
    }

    private static final class Run {
        final Player player;
        final int seconds;
        final Consumer<Result> done;
        double recenterHz;
        int corrections;
        double rtt = Double.NaN;
        double maxDeviation;
        long packetsRecenter;
        double pinHz;
        long packetsPin;
        boolean pinClick;
        boolean waitingForClick;

        Run(Player player, int seconds, Consumer<Result> done) {
            this.player = player;
            this.seconds = seconds;
            this.done = done;
        }
    }

    private final Logger log;
    private final CursorEngine engine;
    private final Scheduler scheduler;
    private final Map<UUID, Run> runs = new ConcurrentHashMap<>();

    public CursorLab(Logger log, CursorEngine engine, Scheduler scheduler) {
        this.log = log;
        this.engine = engine;
        this.scheduler = scheduler;
    }

    public boolean isRunning(UUID player) {
        return runs.containsKey(player);
    }

    /** Starts the lab for a player who has no screen open. {@code enter} opens the lab screen in the given mode. */
    public Optional<String> start(Player player, int seconds, java.util.function.Function<CursorSettings.Mode, Optional<String>> enter,
                                  Runnable leave, Consumer<Result> done) {
        if (runs.containsKey(player.getUniqueId())) {
            return Optional.of("lab already running");
        }
        if (!engine.packetsAvailable()) {
            return Optional.of("server internals unavailable: only SLOT_GRID works on this server, nothing to measure");
        }
        Run run = new Run(player, Math.max(3, Math.min(60, seconds)), done);
        runs.put(player.getUniqueId(), run);
        say(player, "Cursor Lab: phase 1/2, RECENTER for " + run.seconds + " s. Move the mouse around.");
        Optional<String> err = enter.apply(CursorSettings.Mode.RECENTER);
        if (err.isPresent()) {
            runs.remove(player.getUniqueId());
            return err;
        }
        engine.session(player.getUniqueId()).ifPresent(s -> s.setClickOverride((sess, click) -> { }));
        scheduler.runLater(() -> phaseOneDone(run, enter, leave), run.seconds * 20L);
        return Optional.empty();
    }

    private void phaseOneDone(Run run, java.util.function.Function<CursorSettings.Mode, Optional<String>> enter, Runnable leave) {
        Player player = run.player;
        Optional<CursorSession> session = engine.session(player.getUniqueId());
        if (session.isEmpty() || !player.isOnline()) {
            finish(run, "aborted");
            return;
        }
        PlayerSink sink = session.get().sink();
        run.recenterHz = sink.packetRateHz();
        run.packetsRecenter = sink.rotationPackets();
        run.corrections = session.get().corrections();
        run.rtt = sink.averageAcceptRttMillis();
        run.maxDeviation = sink.maxDeviation();
        leave.run();
        say(player, "Phase 2/2, CAMERA_PIN for " + run.seconds + " s. Move the mouse, then LEFT-CLICK when asked.");
        scheduler.runLater(() -> {
            if (!player.isOnline()) {
                finish(run, "aborted");
                return;
            }
            Optional<String> err = enter.apply(CursorSettings.Mode.CAMERA_PIN);
            if (err.isPresent()) {
                say(player, "CAMERA_PIN could not start: " + err.get());
                finish(run, "RECENTER (camera pin failed to engage)");
                return;
            }
            engine.session(player.getUniqueId()).ifPresent(s -> s.setClickOverride((sess, click) -> {
                if (run.waitingForClick && click == CursorSession.Click.LEFT) {
                    run.pinClick = true;
                }
            }));
            scheduler.runLater(() -> {
                run.waitingForClick = true;
                say(player, "LEFT-CLICK now.");
            }, Math.max(20L, run.seconds * 20L - 60L));
            scheduler.runLater(() -> {
                Optional<CursorSession> s = engine.session(player.getUniqueId());
                if (s.isPresent()) {
                    run.pinHz = s.get().sink().packetRateHz();
                    run.packetsPin = s.get().sink().rotationPackets();
                }
                leave.run();
                boolean pinUsable = run.pinClick && run.pinHz >= Math.max(1.0, run.recenterHz * 0.8);
                finish(run, pinUsable ? "CAMERA_PIN (no corrections needed; confirm the picture is still with your own eyes)"
                        : run.pinClick ? "RECENTER (camera pin lost rotation input)" : "RECENTER (no click received while pinned)");
            }, run.seconds * 20L);
        }, 20L);
    }

    private void finish(Run run, String recommendation) {
        runs.remove(run.player.getUniqueId());
        Result result = new Result(run.recenterHz, run.corrections, run.rtt, run.maxDeviation, run.pinHz, run.pinClick,
                recommendation, run.packetsRecenter, run.packetsPin);
        for (String line : result.lines()) {
            log.info("[lab " + run.player.getName() + "] " + line);
            if (run.player.isOnline()) {
                run.player.sendMessage(Component.text(line, NamedTextColor.YELLOW));
            }
        }
        run.done.accept(result);
    }

    private static void say(Player player, String text) {
        player.sendMessage(Component.text(text, NamedTextColor.AQUA));
    }
}
