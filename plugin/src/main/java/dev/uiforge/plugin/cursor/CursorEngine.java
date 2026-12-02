package dev.uiforge.plugin.cursor;

import com.google.gson.JsonObject;
import dev.uiforge.core.Brand;
import dev.uiforge.core.glyph.GlyphKey;
import dev.uiforge.core.glyph.GlyphLayout;
import dev.uiforge.core.glyph.SpaceDecomposer;
import dev.uiforge.core.layout.Placed;
import dev.uiforge.core.layout.Viewport;
import dev.uiforge.nms.PacketInterceptor;
import dev.uiforge.plugin.pack.PackService;
import dev.uiforge.plugin.player.PlayerData;
import dev.uiforge.plugin.player.PlayerDataStore;
import dev.uiforge.plugin.player.PlayerViewports;
import dev.uiforge.plugin.project.Project;
import dev.uiforge.plugin.scheduler.Scheduler;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;

/**
 * Owns cursor sessions: enters (snapshot to disk first, then freeze, hidden items, packet arming), ticks (deltas to
 * pixels, smoothing, clamping, pointer events, timeout, lock maintenance) and exits (restore everything) on every
 * path. Also keeps a packet sink attached to every online player for the HUD conflict watch.
 */
public final class CursorEngine {

    /** Where the engine reports pointer movement and clicks when no override is installed. */
    public interface Target {
        void pointer(Player player, int x, int y);

        boolean click(Player player, CursorSession.Click click);

        void closeRequested(Player player);

        void shortcut(Player player);

        void scroll(Player player, int direction);

        Supplier<List<Placed>> layoutFor(Player player);

        String renderText(Player player, String template);
    }

    private final Plugin plugin;
    private final Logger log;
    private final Scheduler scheduler;
    private final Supplier<Project> project;
    private final PackService packs;
    private final PlayerDataStore playerData;
    private final PlayerViewports viewports;
    private final Optional<PacketInterceptor> packets;
    private final Map<UUID, PlayerSink> sinks = new ConcurrentHashMap<>();
    private final Map<UUID, CursorSession> sessions = new ConcurrentHashMap<>();
    private final Map<UUID, DisplayCursorRenderer> displays = new ConcurrentHashMap<>();
    private final Map<UUID, CursorSettings.Mode> lastModeByPlayer = new ConcurrentHashMap<>();
    private volatile CursorSettings settings;
    private Target target;
    private Scheduler.Task ticker;

    public CursorEngine(Plugin plugin, Logger log, Scheduler scheduler, Supplier<Project> project, PackService packs,
                        PlayerDataStore playerData, PlayerViewports viewports, Optional<PacketInterceptor> packets) {
        this.plugin = plugin;
        this.log = log;
        this.scheduler = scheduler;
        this.project = project;
        this.packs = packs;
        this.playerData = playerData;
        this.viewports = viewports;
        this.packets = packets;
        this.settings = CursorSettings.from(project.get().cursorDoc());
    }

    public void setTarget(Target target) {
        this.target = target;
    }

    public Map<UUID, PlayerSink> sinks() {
        return sinks;
    }

    public CursorSettings settings() {
        return settings;
    }

    public void reload(Project p) {
        settings = CursorSettings.from(p.cursorDoc());
        requireCursorGlyphs(viewports.defaultViewport());
    }

    public boolean packetsAvailable() {
        return packets.isPresent();
    }

    public void start() {
        ticker = scheduler.repeat(this::tick, 1, 1);
        for (Player p : Bukkit.getOnlinePlayers()) {
            attach(p);
        }
        requireCursorGlyphs(viewports.defaultViewport());
    }

    public void stop() {
        if (ticker != null) {
            ticker.cancel();
        }
        for (CursorSession s : List.copyOf(sessions.values())) {
            exit(s.player(), "plugin disabled");
        }
        for (Player p : Bukkit.getOnlinePlayers()) {
            detach(p);
        }
    }

    // --- per player packet sink ----------------------------------------------------------------------------------

    public void attach(Player player) {
        PlayerSink sink = sinks.computeIfAbsent(player.getUniqueId(), k -> new PlayerSink());
        packets.ifPresent(p -> {
            try {
                p.attach(player, sink);
            } catch (IllegalStateException e) {
                log.log(Level.WARNING, "could not attach packet handler for " + player.getName(), e);
            }
        });
    }

    public void detach(Player player) {
        packets.ifPresent(p -> p.detach(player));
        sinks.remove(player.getUniqueId());
    }

    public Optional<PlayerSink> sink(UUID player) {
        return Optional.ofNullable(sinks.get(player));
    }

    // --- sessions ----------------------------------------------------------------------------------------------------

    public Optional<CursorSession> session(UUID player) {
        return Optional.ofNullable(sessions.get(player));
    }

    public boolean isGeyser(Player player) {
        boolean floodgate = Bukkit.getPluginManager().getPlugin("floodgate") != null;
        boolean xuidShaped = player.getUniqueId().getMostSignificantBits() == 0L;
        String brand = player.getClientBrandName();
        return (floodgate && xuidShaped) || (brand != null && brand.toLowerCase(java.util.Locale.ROOT).contains("geyser"));
    }

    /** Resolves AUTO: packet strategies need the interceptor; Bedrock players get the slot grid. */
    public CursorSettings.Mode resolveMode(Player player, Optional<CursorSettings.Mode> requested) {
        CursorSettings.Mode mode = requested.orElse(settings.mode());
        PlayerData data = playerData.get(player.getUniqueId());
        if (requested.isEmpty() && data.cursor().mode().isPresent()) {
            try {
                mode = CursorSettings.Mode.valueOf(data.cursor().mode().get());
            } catch (IllegalArgumentException ignored) {
                // stale value in the player file
            }
        }
        if (isGeyser(player)) {
            return CursorSettings.Mode.SLOT_GRID;
        }
        if (mode == CursorSettings.Mode.AUTO) {
            mode = packets.isPresent() ? CursorSettings.Mode.RECENTER : CursorSettings.Mode.SLOT_GRID;
        }
        if (mode != CursorSettings.Mode.SLOT_GRID && packets.isEmpty()) {
            mode = CursorSettings.Mode.SLOT_GRID;
        }
        return mode;
    }

    public CursorSettings.RendererKind resolveRenderer(Player player) {
        PlayerData data = playerData.get(player.getUniqueId());
        CursorSettings.RendererKind r = settings.renderer();
        if (data.cursor().renderer().isPresent()) {
            try {
                r = CursorSettings.RendererKind.valueOf(data.cursor().renderer().get());
            } catch (IllegalArgumentException ignored) {
                // stale
            }
        }
        return r == CursorSettings.RendererKind.AUTO ? CursorSettings.RendererKind.GLYPH : r;
    }

    private CameraLock lockFor(CursorSettings.Mode mode) {
        return switch (mode) {
            case RECENTER -> new RecenterLock(packets.orElseThrow(), settings.recenterDegrees());
            case CAMERA_PIN -> new CameraPinLock(packets.orElseThrow());
            case SLOT_GRID -> new SlotGridLock(settings.slotGridRows(), settings.slotGridTitle(),
                    p -> target.renderText(p, settings.slotGridTitle()));
            case AUTO -> throw new IllegalStateException("unresolved mode");
        };
    }

    /**
     * Enters cursor mode. Order matters: snapshot written to disk, then the body is frozen, then items and packets.
     * Returns the reason when it failed (nothing is left changed in that case).
     */
    public Optional<String> enter(Player player, Optional<CursorSettings.Mode> requestedMode) {
        if (sessions.containsKey(player.getUniqueId())) {
            return Optional.empty();
        }
        if (target == null) {
            return Optional.of("cursor engine has no target");
        }
        CursorSettings.Mode mode = resolveMode(player, requestedMode);
        UUID id = player.getUniqueId();
        PlayerSink sink = sinks.computeIfAbsent(id, k -> new PlayerSink());
        Viewport viewport = viewports.of(id);
        CursorSettings current = settings;
        PlayerData data = playerData.get(id);
        if (data.cursor().sensitivity().isPresent()) {
            current = withSensitivity(current, data.cursor().sensitivity().getAsDouble());
        }

        JsonObject snapshot = SessionSnapshot.capture(player, mode);
        try {
            playerData.saveNow(id, data.withSession(Optional.of(snapshot)));
        } catch (IOException e) {
            log.log(Level.SEVERE, "cannot write the session snapshot for " + player.getName() + "; refusing cursor mode", e);
            return Optional.of("could not save your state to disk");
        }

        CameraLock lock = lockFor(mode);
        CursorSettings settingsForSession = current;
        CursorSession session = new CursorSession(player, sink, settingsForSession, mode, resolveRenderer(player), lock, viewport,
                scheduler.currentTick(), snapshot, target.layoutFor(player), t -> target.renderText(player, t));
        try {
            lock.engage(session);
            SessionSnapshot.recordStands(snapshot, session.vehicleStand().map(s -> s.getUniqueId()),
                    session.cameraStand().map(s -> s.getUniqueId()));
            playerData.saveNow(id, data.withSession(Optional.of(snapshot)));
            if (mode != CursorSettings.Mode.SLOT_GRID) {
                ItemStack hidden = HiddenItem.create(current.hiddenItemMaterial(), current.hiddenItemModel());
                for (int i = 0; i < 9; i++) {
                    player.getInventory().setItem(i, hidden.clone());
                }
                player.getInventory().setHeldItemSlot(4);
                player.setInvulnerable(current.safety().blockDamage() || player.isInvulnerable());
            }
        } catch (RuntimeException | IOException e) {
            log.log(Level.WARNING, "entering cursor mode failed for " + player.getName(), e);
            lock.disengage(session);
            restore(player, snapshot);
            return Optional.of("could not freeze the camera: " + e.getMessage());
        }
        sessions.put(id, session);
        lastModeByPlayer.put(id, mode);
        requireCursorGlyphs(viewport);
        if (session.renderer() == CursorSettings.RendererKind.DISPLAY && mode != CursorSettings.Mode.SLOT_GRID) {
            spawnDisplay(session);
        }
        return Optional.empty();
    }

    private static CursorSettings withSensitivity(CursorSettings s, double sensitivity) {
        return new CursorSettings(s.mode(), s.renderer(), s.image(), s.hotspotX(), s.hotspotY(), sensitivity, s.precisionMultiplier(),
                s.invertY(), s.recenterDegrees(), s.clampMargin(), s.smoothing(), s.hiddenItemMaterial(), s.hiddenItemModel(),
                s.scrollEnabled(), s.stepsPerNotch(), s.closeKey(), s.shortcutKey(), s.safety(), s.slotGridRows(), s.slotGridTitle());
    }

    private void spawnDisplay(CursorSession session) {
        Optional<String> image = settings.image();
        if (image.isEmpty()) {
            return;
        }
        var info = project.get().image(image.get());
        if (info.isEmpty()) {
            return;
        }
        int height = info.get().frameHeight();
        GlyphKey key = DisplayCursorRenderer.glyphKey(image.get(), height);
        int cp = packs.allocator().glyph(key);
        GlyphLayout.Requirements req = GlyphLayout.Requirements.empty();
        req.glyphs().add(key);
        packs.require(req);
        DisplayCursorRenderer renderer = new DisplayCursorRenderer(session.player(), session.viewport(), session.centerYaw(),
                session.centerPitch(), cp, height);
        renderer.spawn(plugin);
        displays.put(session.player().getUniqueId(), renderer);
    }

    /**
     * Pre-allocates every glyph the GLYPH cursor can need for a viewport (one ascent per pixel row) and every space
     * advance, so moving the cursor never triggers a pack rebuild. Rows are bucketed to 32 px so a few viewport
     * heights share one set.
     */
    public void requireCursorGlyphs(Viewport viewport) {
        Optional<String> image = settings.image();
        if (image.isEmpty()) {
            return;
        }
        var info = project.get().image(image.get());
        if (info.isEmpty()) {
            return;
        }
        int height = info.get().frameHeight();
        int rows = ((viewport.height() + settings.clampMargin()) / 32 + 1) * 32;
        GlyphLayout.Requirements req = GlyphLayout.Requirements.empty();
        // Cursor glyphs hang from the boss bar line (origin y = 3): top = 3 + 7 - ascent  =>  ascent = 10 - top.
        for (int top = -settings.clampMargin(); top <= rows; top++) {
            int ascent = GlyphLayout.ASCENT_BASE + dev.uiforge.core.layout.CarrierGeometry.BOSSBAR_FIRST_Y
                    - dev.uiforge.core.layout.CarrierGeometry.BOSSBAR_NAME_OFFSET - top;
            if (ascent <= height) {
                req.glyphs().add(GlyphKey.of(image.get(), height, ascent, 0));
            }
        }
        for (int e = 0; e <= SpaceDecomposer.MAX_EXPONENT; e++) {
            req.spaces().add(1 << e);
            req.spaces().add(-(1 << e));
        }
        req.glyphs().add(DisplayCursorRenderer.glyphKey(image.get(), height));
        for (GlyphKey k : req.glyphs()) {
            packs.allocator().glyph(k);
        }
        for (int q : req.spaces()) {
            packs.allocator().space(q);
        }
        packs.require(req);
    }

    /** Leaves cursor mode and restores the player. Safe to call when no session exists. */
    public void exit(Player player, String reason) {
        CursorSession session = sessions.remove(player.getUniqueId());
        if (session == null) {
            return;
        }
        session.setExitReason(reason);
        DisplayCursorRenderer display = displays.remove(player.getUniqueId());
        if (display != null) {
            display.remove();
        }
        try {
            session.lock().disengage(session);
        } catch (RuntimeException e) {
            log.log(Level.WARNING, "disengage failed for " + player.getName(), e);
        }
        restore(player, session.snapshot());
        session.exitHook().ifPresent(hook -> {
            try {
                hook.run();
            } catch (RuntimeException e) {
                log.log(Level.WARNING, "exit hook failed", e);
            }
        });
    }

    private void restore(Player player, JsonObject snapshot) {
        if (player.isOnline()) {
            SessionSnapshot.restore(player, snapshot, settings.hiddenItemModel());
        }
        PlayerData data = playerData.get(player.getUniqueId());
        try {
            playerData.saveNow(player.getUniqueId(), data.withSession(Optional.empty()));
        } catch (IOException e) {
            log.log(Level.WARNING, "could not clear the session snapshot for " + player.getName(), e);
        }
    }

    /** Crash recovery: a snapshot left on disk means the player never got restored. */
    public void restoreIfLeftOver(Player player) {
        PlayerData data = playerData.get(player.getUniqueId());
        if (data.session().isEmpty()) {
            return;
        }
        log.info("restoring " + player.getName() + " from a cursor session that did not end cleanly");
        JsonObject snapshot = data.session().get();
        SessionSnapshot.restore(player, snapshot, settings.hiddenItemModel());
        SessionSnapshot.location(snapshot).ifPresent(loc -> {
            if (!loc.getWorld().equals(player.getWorld()) || loc.distanceSquared(player.getLocation()) > 4) {
                player.teleport(loc);
            }
        });
        try {
            playerData.saveNow(player.getUniqueId(), data.withSession(Optional.empty()));
        } catch (IOException e) {
            log.log(Level.WARNING, "could not clear the recovered session snapshot", e);
        }
        player.sendMessage(Component.text(Brand.NAME + ": your state from an interrupted menu session was restored.", NamedTextColor.YELLOW));
    }

    // --- tick ---------------------------------------------------------------------------------------------------------

    private void tick() {
        long tick = scheduler.currentTick();
        for (CursorSession session : List.copyOf(sessions.values())) {
            Player player = session.player();
            if (!player.isOnline()) {
                exit(player, "offline");
                continue;
            }
            try {
                tickSession(session, tick);
            } catch (RuntimeException e) {
                log.log(Level.WARNING, "cursor tick failed for " + player.getName() + "; leaving cursor mode", e);
                exit(player, "error");
            }
        }
    }

    private void tickSession(CursorSession session, long tick) {
        Player player = session.player();
        CursorSettings s = session.settings();
        long timeoutTicks = s.safety().timeoutSeconds() * 20L;
        if (tick - session.lastInputTick() > timeoutTicks) {
            player.sendMessage(Component.text(Brand.NAME + ": menu closed after " + s.safety().timeoutSeconds() + " s without input.", NamedTextColor.GRAY));
            exit(player, "timeout");
            target.closeRequested(player);
            return;
        }
        if (session.mode() == CursorSettings.Mode.SLOT_GRID) {
            return;
        }
        PlayerSink sink = session.sink();
        double yaw = sink.drainYaw();
        double pitch = sink.drainPitch();
        boolean moved = session.advance(yaw, pitch, tick);
        session.lock().tick(session);
        if (moved || tick == session.startTick() + 1) {
            target.pointer(player, session.cursorX(), session.cursorY());
            DisplayCursorRenderer display = displays.get(player.getUniqueId());
            if (display != null) {
                display.move(session.cursorX(), session.cursorY());
            }
        }
        // The vehicle must still exist (another plugin may have removed it): otherwise the body would move.
        if (session.vehicleStand().isPresent() && !session.vehicleStand().get().isValid()) {
            log.warning(player.getName() + ": cursor seat vanished; leaving cursor mode");
            exit(player, "seat removed");
            target.closeRequested(player);
        }
    }

    // --- input routing (called by the listener) -----------------------------------------------------------------------

    public void click(Player player, CursorSession.Click click) {
        CursorSession session = sessions.get(player.getUniqueId());
        if (session == null) {
            return;
        }
        session.touch(scheduler.currentTick());
        Optional<BiConsumer<CursorSession, CursorSession.Click>> override = session.clickOverride();
        if (override.isPresent()) {
            override.get().accept(session, click);
        } else {
            target.click(player, click);
        }
    }

    public void key(Player player, CursorSession.KeyAction action) {
        CursorSession session = sessions.get(player.getUniqueId());
        if (session == null) {
            return;
        }
        session.touch(scheduler.currentTick());
        if (session.keyOverride().isPresent()) {
            session.keyOverride().get().accept(session, action);
            return;
        }
        if (action == CursorSession.KeyAction.CLOSE) {
            target.closeRequested(player);
        } else {
            target.shortcut(player);
        }
    }

    public void scroll(Player player, int direction) {
        CursorSession session = sessions.get(player.getUniqueId());
        if (session == null || !session.settings().scrollEnabled() || direction == 0) {
            return;
        }
        session.touch(scheduler.currentTick());
        int steps = direction * session.settings().stepsPerNotch();
        if (session.scrollOverride().isPresent()) {
            session.scrollOverride().get().accept(steps);
        } else {
            target.scroll(player, steps);
        }
    }

    /** Which key (close or shortcut) a swap-hands press means, by configuration. */
    public Optional<CursorSession.KeyAction> keyForSwapHand() {
        return keyFor(CursorSettings.Key.SWAP_HAND);
    }

    public Optional<CursorSession.KeyAction> keyForDrop() {
        return keyFor(CursorSettings.Key.DROP);
    }

    private Optional<CursorSession.KeyAction> keyFor(CursorSettings.Key key) {
        if (settings.closeKey() == key) {
            return Optional.of(CursorSession.KeyAction.CLOSE);
        }
        if (settings.shortcutKey() == key) {
            return Optional.of(CursorSession.KeyAction.SHORTCUT);
        }
        return Optional.empty();
    }

    /** Slot grid click: maps the inventory slot to an element id. */
    public Optional<String> slotElement(Player player, int slot) {
        CursorSession session = sessions.get(player.getUniqueId());
        return session == null ? Optional.empty() : Optional.ofNullable(session.slotMap().get(slot));
    }

    public Function<Player, Boolean> inSessionPredicate() {
        return p -> sessions.containsKey(p.getUniqueId());
    }

    public int sessionCount() {
        return sessions.size();
    }
}
