package dev.uiforge.plugin.screen;

import dev.uiforge.core.Brand;
import dev.uiforge.core.expr.Expr;
import dev.uiforge.core.expr.ExprException;
import dev.uiforge.core.layout.Placed;
import dev.uiforge.core.model.Action;
import dev.uiforge.core.model.ButtonState;
import dev.uiforge.core.model.Element;
import dev.uiforge.core.model.Screen;
import dev.uiforge.plugin.hud.HudManager;
import dev.uiforge.plugin.pack.PackDelivery;
import dev.uiforge.plugin.project.Project;
import dev.uiforge.plugin.render.PlayerRenderState;
import dev.uiforge.plugin.scheduler.Scheduler;
import dev.uiforge.plugin.vars.PlayerEnv;
import dev.uiforge.plugin.vars.VariableRegistry;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.logging.Logger;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerQuitEvent;

/**
 * Opens and closes screens and routes clicks to button actions. One screen per player. The cursor engine (Phase 3)
 * drives {@link #pointer} and {@link #click}; without it a screen is view-only (close key still works).
 */
public final class ScreenManager implements Listener {

    private final Logger log;
    private final Supplier<Project> project;
    private final HudManager huds;
    private final PackDelivery delivery;
    private final VariableRegistry vars;
    private final Scheduler scheduler;
    private final ActionExecutor actions;
    private final Map<UUID, ScreenSession> sessions = new ConcurrentHashMap<>();
    private final Map<String, Expr> expressions = new ConcurrentHashMap<>();
    private final List<Consumer<ScreenSession>> openListeners = new CopyOnWriteArrayList<>();
    private final List<Consumer<ScreenSession>> closeListeners = new CopyOnWriteArrayList<>();

    public ScreenManager(Logger log, Supplier<Project> project, HudManager huds, PackDelivery delivery, VariableRegistry vars,
                         Scheduler scheduler) {
        this.log = log;
        this.project = project;
        this.huds = huds;
        this.delivery = delivery;
        this.vars = vars;
        this.scheduler = scheduler;
        this.actions = new ActionExecutor(log, () -> project.get().config(), (p, id) -> open(p, id), this::close);
    }

    public ActionExecutor actions() {
        return actions;
    }

    public void onOpen(Consumer<ScreenSession> listener) {
        openListeners.add(listener);
    }

    public void onClose(Consumer<ScreenSession> listener) {
        closeListeners.add(listener);
    }

    public Optional<ScreenSession> session(UUID player) {
        return Optional.ofNullable(sessions.get(player));
    }

    /** Opens a screen; returns a reason when it could not be opened. */
    public Optional<String> open(Player player, String screenId) {
        Project p = project.get();
        Optional<Screen> screenOpt = p.screen(screenId);
        if (screenOpt.isEmpty()) {
            return Optional.of("unknown screen '" + screenId + "'");
        }
        return openScreen(player, screenOpt.get(), Optional.empty());
    }

    /** Opens a screen definition that is not part of the project (calibration, lab). */
    public Optional<String> openVirtual(Player player, Screen screen, Optional<dev.uiforge.plugin.cursor.CursorSettings.Mode> mode) {
        return openScreen(player, screen, mode);
    }

    private Optional<String> openScreen(Player player, Screen screen, Optional<dev.uiforge.plugin.cursor.CursorSettings.Mode> mode) {
        Project p = project.get();
        if (screen.permission().isPresent() && !player.hasPermission(screen.permission().get())) {
            return Optional.of("no permission for screen '" + screen.id() + "'");
        }
        if (!delivery.isCurrent(player)) {
            player.sendMessage(Component.text(p.lang(player.locale().toString()).get("pack.missing")
                    .orElse("Accept the " + Brand.NAME + " resource pack to see this menu.")));
            return Optional.of("resource pack not loaded");
        }
        close(player);
        long now = scheduler.currentTick();
        UUID id = player.getUniqueId();
        ScreenSession session = new ScreenSession(player, screen, now, () -> huds.lastLayout(id, "screen:" + screen.id()),
                expr -> test(player, expr));
        sessions.put(id, session);
        huds.setScreenLayer(id, session);
        if (cursor != null) {
            Optional<String> err = cursor.enter(player, mode);
            if (err.isPresent()) {
                sessions.remove(id);
                huds.removeScreenLayer(id);
                return Optional.of("cursor: " + err.get());
            }
            cursor.session(id).ifPresent(cs -> {
                if (cs.mode() != dev.uiforge.plugin.cursor.CursorSettings.Mode.SLOT_GRID
                        && cs.renderer() == dev.uiforge.plugin.cursor.CursorSettings.RendererKind.GLYPH) {
                    String image = screen.cursorImage().or(() -> cursor.settings().image()).orElse(null);
                    if (image != null) {
                        session.setCursorAppearance(Optional.of(new ScreenSession.CursorAppearance(image,
                                cursor.settings().hotspotX(), cursor.settings().hotspotY())));
                    }
                }
            });
        }
        screen.openSound().ifPresent(s -> ActionExecutor.play(player, s));
        for (Consumer<ScreenSession> l : openListeners) {
            l.accept(session);
        }
        return Optional.empty();
    }

    private dev.uiforge.plugin.cursor.CursorEngine cursor;
    private dev.uiforge.plugin.cursor.Calibration calibration;

    /** Wires the cursor engine (Phase 3). Without it screens are view-only. */
    public void attachCursor(dev.uiforge.plugin.cursor.CursorEngine engine, dev.uiforge.plugin.cursor.Calibration calibration) {
        this.cursor = engine;
        this.calibration = calibration;
        engine.setTarget(new dev.uiforge.plugin.cursor.CursorEngine.Target() {
            public void pointer(Player player, int x, int y) { ScreenManager.this.pointer(player, x, y); }
            public boolean click(Player player, dev.uiforge.plugin.cursor.CursorSession.Click click) {
                return ScreenManager.this.click(player, click == dev.uiforge.plugin.cursor.CursorSession.Click.LEFT
                        ? ScreenSession.Click.LEFT : ScreenSession.Click.RIGHT);
            }
            public void closeRequested(Player player) { close(player); }
            public void shortcut(Player player) { shortcutListeners.forEach(l -> l.accept(player)); }
            public void scroll(Player player, int direction) { scrollListeners.forEach(l -> l.accept(player, direction)); }
            public java.util.function.Supplier<List<Placed>> layoutFor(Player player) {
                return () -> session(player.getUniqueId()).map(s -> huds.lastLayout(player.getUniqueId(), s.id())).orElse(List.of());
            }
            public String renderText(Player player, String template) {
                return new PlayerRenderState(player, project.get(), vars, scheduler.currentTick(), 0,
                        id -> ButtonState.Kind.NORMAL).render(template);
            }
        });
    }

    private final List<Consumer<Player>> shortcutListeners = new CopyOnWriteArrayList<>();
    private final List<java.util.function.BiConsumer<Player, Integer>> scrollListeners = new CopyOnWriteArrayList<>();

    public void onShortcut(Consumer<Player> listener) {
        shortcutListeners.add(listener);
    }

    public void onScroll(java.util.function.BiConsumer<Player, Integer> listener) {
        scrollListeners.add(listener);
    }

    /** Calibration: opens the synthetic screen and arms the measurement. */
    public void openCalibration(Player player) {
        Optional<String> err = openVirtual(player, dev.uiforge.plugin.cursor.Calibration.screen(), Optional.empty());
        if (err.isPresent()) {
            player.sendMessage(Component.text("Cannot calibrate: " + err.get(), NamedTextColor.RED));
            return;
        }
        cursor.session(player.getUniqueId()).ifPresent(calibration::begin);
    }

    /** Cursor Lab: a blank screen with a hint, opened in a specific mode. */
    public Optional<String> openLab(Player player, dev.uiforge.plugin.cursor.CursorSettings.Mode mode) {
        dev.uiforge.core.model.TextStyle hint = dev.uiforge.core.model.TextStyle.plain("Cursor Lab: " + mode + " - move the mouse");
        Screen lab = new Screen("__lab", Optional.of("Lab"), dev.uiforge.core.model.Canvas.DEFAULT, dev.uiforge.core.model.Carrier.BOSSBAR,
                Optional.empty(), Screen.CursorStart.CENTER, Optional.empty(), Screen.CloseKey.SWAP_HAND, Optional.empty(),
                Optional.empty(), Optional.empty(), List.of(new Element.Text(dev.uiforge.core.model.Common.at("hint",
                dev.uiforge.core.model.Anchor.TOP_CENTER, 0, 30), hint)));
        return openVirtual(player, lab, Optional.of(mode));
    }

    /** Slot-grid clicks arrive by element id instead of cursor position. */
    public boolean clickElement(Player player, String elementId) {
        ScreenSession session = sessions.get(player.getUniqueId());
        if (session == null) {
            return false;
        }
        long tick = scheduler.currentTick();
        for (Element element : dev.uiforge.core.model.ModelParser.flatten(session.screen().elements())) {
            if (!element.id().equals(elementId)) {
                continue;
            }
            if (element instanceof Element.Button b) {
                if (!session.isEnabled(b)) {
                    return true;
                }
                actions.execute(player, b.id(), b.actions().click(), state(player, session), tick);
                return true;
            }
            if (element instanceof Element.Slot s) {
                actions.execute(player, s.id(), s.actions().click(), state(player, session), tick);
                return true;
            }
        }
        return false;
    }

    public void close(Player player) {
        ScreenSession session = sessions.remove(player.getUniqueId());
        if (session == null) {
            return;
        }
        huds.removeScreenLayer(player.getUniqueId());
        if (cursor != null) {
            cursor.exit(player, "screen closed");
        }
        session.screen().closeSound().ifPresent(s -> ActionExecutor.play(player, s));
        for (Consumer<ScreenSession> l : closeListeners) {
            l.accept(session);
        }
    }

    public void closeAll() {
        for (ScreenSession s : List.copyOf(sessions.values())) {
            close(s.player());
        }
    }

    private final List<PointerListener> pointerListeners = new CopyOnWriteArrayList<>();

    /** Observers of pointer movement (the editor follows the cursor while an element is grabbed). */
    public interface PointerListener {
        void pointer(Player player, int x, int y);
    }

    public void onPointer(PointerListener listener) {
        pointerListeners.add(listener);
    }

    /** Cursor moved to viewport coordinates; fires hover actions once per element entered. */
    public void pointer(Player player, int x, int y) {
        ScreenSession session = sessions.get(player.getUniqueId());
        if (session == null) {
            return;
        }
        for (PointerListener l : pointerListeners) {
            l.pointer(player, x, y);
        }
        long tick = scheduler.currentTick();
        session.pointer(x, y, tick).ifPresent(hit -> {
            if (hit.element() instanceof Element.Button b) {
                ButtonState hover = b.state(ButtonState.Kind.HOVER);
                if (session.isEnabled(b)) {
                    hover.sound().ifPresent(s -> ActionExecutor.play(player, s));
                    actions.execute(player, b.id() + "#hover", b.actions().hover(), state(player, session), tick);
                }
            }
        });
    }

    /** A click at the current cursor position. Returns true when a button or slot consumed it. */
    public boolean click(Player player, ScreenSession.Click click) {
        ScreenSession session = sessions.get(player.getUniqueId());
        if (session == null) {
            return false;
        }
        Optional<Placed> target = session.target();
        if (target.isEmpty()) {
            return false;
        }
        long tick = scheduler.currentTick();
        Element element = target.get().element();
        if (element instanceof Element.Button b) {
            if (!session.isEnabled(b)) {
                return true;
            }
            session.press(b, tick);
            b.state(ButtonState.Kind.PRESSED).sound().ifPresent(s -> ActionExecutor.play(player, s));
            List<Action> list = click == ScreenSession.Click.LEFT ? b.actions().click() : b.actions().rightClick();
            actions.execute(player, b.id(), list, state(player, session), tick);
            return true;
        }
        if (element instanceof Element.Slot s) {
            List<Action> list = click == ScreenSession.Click.LEFT ? s.actions().click() : s.actions().rightClick();
            actions.execute(player, s.id(), list, state(player, session), tick);
            return true;
        }
        return false;
    }

    private PlayerRenderState state(Player player, ScreenSession session) {
        return new PlayerRenderState(player, project.get(), vars, scheduler.currentTick(), session.startTick(player),
                id -> session.buttonState(id).orElse(ButtonState.Kind.NORMAL));
    }

    private boolean test(Player player, String expression) {
        Expr expr = expressions.get(expression);
        if (expr == null) {
            try {
                expr = Expr.parse(expression);
            } catch (ExprException e) {
                log.warning("bad expression '" + expression + "': " + e.getMessage());
                return false;
            }
            expressions.put(expression, expr);
        }
        return expr.test(new PlayerEnv(player, vars));
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        close(event.getPlayer());
        actions.forget(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent event) {
        close(event.getEntity());
    }

    @EventHandler
    public void onWorldChange(PlayerChangedWorldEvent event) {
        close(event.getPlayer());
    }

    /** Project reload: screens may have changed; re-open sessions on the new definition or close vanished ones. */
    public void onReload(Project p) {
        for (ScreenSession s : List.copyOf(sessions.values())) {
            Player player = s.player();
            close(player);
            if (p.screens().containsKey(s.screen().id())) {
                open(player, s.screen().id());
            }
        }
        expressions.clear();
    }
}
