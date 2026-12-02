package dev.uiforge.plugin.cursor;

import com.google.gson.JsonObject;
import dev.uiforge.core.layout.Placed;
import dev.uiforge.core.layout.Viewport;
import dev.uiforge.core.smoothing.CriticallyDampedSpring;
import dev.uiforge.core.smoothing.OneEuroFilter;
import dev.uiforge.core.smoothing.VelocityExtrapolator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.Supplier;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;

/** State of one player's cursor session. Mutated on the main thread only (the sink is the network-side part). */
public final class CursorSession {

    public enum Click { LEFT, RIGHT }

    public enum KeyAction { CLOSE, SHORTCUT }

    private final Player player;
    private final PlayerSink sink;
    private final CursorSettings settings;
    private final CursorSettings.Mode mode;
    private final CursorSettings.RendererKind renderer;
    private final CameraLock lock;
    private final Viewport viewport;
    private final long startTick;
    private final JsonObject snapshot;
    private final Supplier<List<Placed>> layoutSupplier;
    private final Function<String, String> textRenderer;
    private final float centerYaw;
    private final float centerPitch;
    private final OneEuroFilter euroX;
    private final OneEuroFilter euroY;
    private final CriticallyDampedSpring springX;
    private final CriticallyDampedSpring springY;
    private final VelocityExtrapolator extraX;
    private final VelocityExtrapolator extraY;
    private double rawX;
    private double rawY;
    private int cursorX;
    private int cursorY;
    private long lastInputTick;
    private int corrections;
    private boolean clampToViewport = true;
    private Optional<ArmorStand> vehicleStand = Optional.empty();
    private Optional<ArmorStand> cameraStand = Optional.empty();
    private Optional<Inventory> inventory = Optional.empty();
    private Map<Integer, String> slotMap = Map.of();
    private BiConsumer<CursorSession, Click> clickOverride;
    private BiConsumer<CursorSession, KeyAction> keyOverride;
    private java.util.function.IntConsumer scrollOverride;
    private Runnable exitHook;
    private String exitReason = "";

    CursorSession(Player player, PlayerSink sink, CursorSettings settings, CursorSettings.Mode mode,
                  CursorSettings.RendererKind renderer, CameraLock lock, Viewport viewport, long startTick, JsonObject snapshot,
                  Supplier<List<Placed>> layoutSupplier, Function<String, String> textRenderer) {
        this.player = player;
        this.sink = sink;
        this.settings = settings;
        this.mode = mode;
        this.renderer = renderer;
        this.lock = lock;
        this.viewport = viewport;
        this.startTick = startTick;
        this.lastInputTick = startTick;
        this.snapshot = snapshot;
        this.layoutSupplier = layoutSupplier;
        this.textRenderer = textRenderer;
        this.centerYaw = player.getLocation().getYaw();
        this.centerPitch = player.getLocation().getPitch();
        CursorSettings.Smoothing s = settings.smoothing();
        this.euroX = new OneEuroFilter(s.minCutoff(), s.beta(), s.dCutoff());
        this.euroY = new OneEuroFilter(s.minCutoff(), s.beta(), s.dCutoff());
        this.springX = new CriticallyDampedSpring(s.springFrequency(), s.springDamping());
        this.springY = new CriticallyDampedSpring(s.springFrequency(), s.springDamping());
        this.extraX = new VelocityExtrapolator(32);
        this.extraY = new VelocityExtrapolator(32);
        resetCursor(viewport.width() / 2.0, viewport.height() / 2.0);
    }

    public void resetCursor(double x, double y) {
        rawX = x;
        rawY = y;
        euroX.reset(x);
        euroY.reset(y);
        springX.reset(x);
        springY.reset(y);
        extraX.reset(x);
        extraY.reset(y);
        cursorX = (int) Math.round(x);
        cursorY = (int) Math.round(y);
    }

    /** Applies accumulated rotation deltas (degrees) and advances the filters by one tick. Returns true when moved. */
    boolean advance(double yawDeltaDeg, double pitchDeltaDeg, long tick) {
        boolean precision = sink.sneaking();
        double dx = CursorMath.pixels(yawDeltaDeg, settings.sensitivity(), precision, settings.precisionMultiplier());
        double dy = CursorMath.pixels(pitchDeltaDeg, settings.sensitivity(), precision, settings.precisionMultiplier());
        if (settings.invertY()) {
            dy = -dy;
        }
        if (dx != 0 || dy != 0) {
            lastInputTick = tick;
        }
        int margin = clampToViewport ? settings.clampMargin() : 4096;
        rawX = CursorMath.clamp(rawX + dx, viewport.width(), margin);
        rawY = CursorMath.clamp(rawY + dy, viewport.height(), margin);
        double dt = 0.05;
        double fx;
        double fy;
        switch (settings.smoothing().filter()) {
            case ONE_EURO -> {
                fx = euroX.filter(rawX, dt);
                fy = euroY.filter(rawY, dt);
            }
            case SPRING -> {
                fx = springX.update(rawX, dt);
                fy = springY.update(rawY, dt);
            }
            default -> {
                fx = rawX;
                fy = rawY;
            }
        }
        extraX.sample(fx, dt);
        extraY.sample(fy, dt);
        double ahead = settings.smoothing().extrapolateTicks() * dt;
        int nx = (int) Math.round(CursorMath.clamp(extraX.predict(ahead), viewport.width(), margin));
        int ny = (int) Math.round(CursorMath.clamp(extraY.predict(ahead), viewport.height(), margin));
        boolean moved = nx != cursorX || ny != cursorY;
        cursorX = nx;
        cursorY = ny;
        return moved;
    }

    public Player player() {
        return player;
    }

    public PlayerSink sink() {
        return sink;
    }

    public CursorSettings settings() {
        return settings;
    }

    public CursorSettings.Mode mode() {
        return mode;
    }

    public CursorSettings.RendererKind renderer() {
        return renderer;
    }

    public CameraLock lock() {
        return lock;
    }

    public Viewport viewport() {
        return viewport;
    }

    public long startTick() {
        return startTick;
    }

    public long lastInputTick() {
        return lastInputTick;
    }

    public void touch(long tick) {
        lastInputTick = tick;
    }

    public JsonObject snapshot() {
        return snapshot;
    }

    public Supplier<List<Placed>> layoutSupplier() {
        return layoutSupplier;
    }

    public String renderText(String template) {
        return textRenderer.apply(template);
    }

    public float centerYaw() {
        return centerYaw;
    }

    public float centerPitch() {
        return centerPitch;
    }

    public int cursorX() {
        return cursorX;
    }

    public int cursorY() {
        return cursorY;
    }

    /** Raw (unfiltered) position, used by calibration where the exact end position matters. */
    public double rawX() {
        return rawX;
    }

    public double rawY() {
        return rawY;
    }

    public void setClampToViewport(boolean clamp) {
        this.clampToViewport = clamp;
    }

    void countCorrection() {
        corrections++;
    }

    public int corrections() {
        return corrections;
    }

    public Optional<ArmorStand> vehicleStand() {
        return vehicleStand;
    }

    void setVehicleStand(Optional<ArmorStand> stand) {
        this.vehicleStand = stand;
    }

    public Optional<ArmorStand> cameraStand() {
        return cameraStand;
    }

    void setCameraStand(Optional<ArmorStand> stand) {
        this.cameraStand = stand;
    }

    public Optional<Inventory> inventory() {
        return inventory;
    }

    void setInventory(Optional<Inventory> inventory) {
        this.inventory = inventory;
    }

    public Map<Integer, String> slotMap() {
        return slotMap;
    }

    void setSlotMap(Map<Integer, String> slotMap) {
        this.slotMap = Map.copyOf(slotMap);
    }

    /** Replaces the default click routing (screen buttons) for calibration and the lab. */
    public void setClickOverride(BiConsumer<CursorSession, Click> override) {
        this.clickOverride = override;
    }

    public Optional<BiConsumer<CursorSession, Click>> clickOverride() {
        return Optional.ofNullable(clickOverride);
    }

    public void setKeyOverride(BiConsumer<CursorSession, KeyAction> override) {
        this.keyOverride = override;
    }

    public Optional<BiConsumer<CursorSession, KeyAction>> keyOverride() {
        return Optional.ofNullable(keyOverride);
    }

    public void setScrollOverride(java.util.function.IntConsumer override) {
        this.scrollOverride = override;
    }

    public Optional<java.util.function.IntConsumer> scrollOverride() {
        return Optional.ofNullable(scrollOverride);
    }

    public void setExitHook(Runnable hook) {
        this.exitHook = hook;
    }

    Optional<Runnable> exitHook() {
        return Optional.ofNullable(exitHook);
    }

    void setExitReason(String reason) {
        this.exitReason = reason;
    }

    public String exitReason() {
        return exitReason;
    }
}
