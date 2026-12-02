package dev.uiforge.plugin.hud;

import dev.uiforge.core.Diagnostic;
import dev.uiforge.core.expr.Expr;
import dev.uiforge.core.expr.ExprException;
import dev.uiforge.core.glyph.GlyphText;
import dev.uiforge.core.layout.CarrierGeometry;
import dev.uiforge.core.layout.Placed;
import dev.uiforge.core.layout.Viewport;
import dev.uiforge.core.model.Anchor;
import dev.uiforge.core.model.ButtonState;
import dev.uiforge.core.model.Carrier;
import dev.uiforge.core.model.Element;
import dev.uiforge.core.model.ModelParser;
import dev.uiforge.plugin.config.PluginConfig;
import dev.uiforge.plugin.pack.PackDelivery;
import dev.uiforge.plugin.player.PlayerViewports;
import dev.uiforge.plugin.project.Project;
import dev.uiforge.plugin.render.PlayerRenderState;
import dev.uiforge.plugin.render.Renderer;
import dev.uiforge.plugin.scheduler.Scheduler;
import dev.uiforge.plugin.vars.PlayerEnv;
import dev.uiforge.plugin.vars.VariableRegistry;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

/**
 * Every tick, for every player with the pack loaded: collect visible layers, assign carrier slots by priority,
 * render what changed, diff and send. Screens are layers too (exclusive ones). Rendering is cached per layer until
 * its refresh interval elapses or its frame signature (animation frames, button states) changes.
 */
public final class HudManager {

    private static final class LayerCache {
        String signature = "";
        long renderedTick = Long.MIN_VALUE;
        Viewport viewport;
        int slotIndex = -1;
        String packSha = "";
        GlyphText text = GlyphText.EMPTY;
        List<Placed> placed = List.of();
    }

    private final Logger log;
    private final Supplier<Project> project;
    private final Renderer renderer;
    private final PackDelivery delivery;
    private final PlayerViewports viewports;
    private final VariableRegistry vars;
    private final Scheduler scheduler;
    private final Map<UUID, PlayerHud> huds = new ConcurrentHashMap<>();
    private final Map<UUID, Map<String, LayerCache>> caches = new HashMap<>();
    private final Map<String, Expr> expressions = new ConcurrentHashMap<>();
    private final List<HudLayer> fileLayers = new ArrayList<>();
    private final Map<UUID, HudLayer> screenLayers = new ConcurrentHashMap<>();
    private final Map<UUID, Map<String, HudLayer>> extraLayers = new ConcurrentHashMap<>();
    private final Map<String, Long> loggedDiagnostics = new HashMap<>();
    private volatile ConflictGuard conflicts = ConflictGuard.NONE;
    private volatile CarrierOwnership ownership = CarrierOwnership.NONE;
    private Scheduler.Task ticker;

    public HudManager(Logger log, Supplier<Project> project, Renderer renderer, PackDelivery delivery,
                      PlayerViewports viewports, VariableRegistry vars, Scheduler scheduler) {
        this.log = log;
        this.project = project;
        this.renderer = renderer;
        this.delivery = delivery;
        this.viewports = viewports;
        this.vars = vars;
        this.scheduler = scheduler;
    }

    public void setConflictGuard(ConflictGuard guard, CarrierOwnership ownership) {
        this.conflicts = guard;
        this.ownership = ownership;
    }

    public void start() {
        reloadLayers(project.get());
        ticker = scheduler.repeat(this::tick, 1, 1);
    }

    public void stop() {
        if (ticker != null) {
            ticker.cancel();
        }
        for (PlayerHud hud : huds.values()) {
            hud.clear();
        }
        huds.clear();
        caches.clear();
    }

    /** Called on project reload: rebuild file layers, drop caches so everything re-renders. */
    public void reloadLayers(Project p) {
        fileLayers.clear();
        long now = scheduler.currentTick();
        for (var hud : p.huds().values()) {
            fileLayers.add(new FileHudLayer(hud, now));
        }
        expressions.clear();
        caches.clear();
    }

    /** Registers (or replaces) the exclusive screen layer of a player. */
    public void setScreenLayer(UUID player, HudLayer layer) {
        screenLayers.put(player, layer);
        caches.remove(player);
    }

    public void removeScreenLayer(UUID player) {
        screenLayers.remove(player);
        caches.remove(player);
    }

    /** Adds a per-player layer that is not a file (HUD preview from the web editor). */
    public void setExtraLayer(UUID player, String layerId, HudLayer layer) {
        extraLayers.computeIfAbsent(player, k -> new ConcurrentHashMap<>()).put(layerId, layer);
        caches.remove(player);
    }

    public void removeExtraLayer(UUID player, String layerId) {
        Map<String, HudLayer> m = extraLayers.get(player);
        if (m != null) {
            m.remove(layerId);
        }
        caches.remove(player);
    }

    /** Last layout of a layer for a player, for hit testing (empty until rendered). */
    public List<Placed> lastLayout(UUID player, String layerId) {
        Map<String, LayerCache> perPlayer = caches.get(player);
        if (perPlayer == null) {
            return List.of();
        }
        LayerCache c = perPlayer.get(layerId);
        return c == null ? List.of() : c.placed;
    }

    public void forget(UUID player) {
        extraLayers.remove(player);
        PlayerHud hud = huds.remove(player);
        if (hud != null) {
            hud.clear();
        }
        caches.remove(player);
    }

    /** Forces re-render of everything for a player (calibration changed). */
    public void invalidate(UUID player) {
        caches.remove(player);
    }

    private boolean test(Player player, String expression) {
        Expr expr = expressions.get(expression);
        if (expr == null) {
            try {
                expr = Expr.parse(expression);
            } catch (ExprException e) {
                logOnce("expr:" + expression, "bad expression '" + expression + "': " + e.getMessage());
                return false;
            }
            expressions.put(expression, expr);
        }
        try {
            return expr.test(new PlayerEnv(player, vars));
        } catch (RuntimeException e) {
            return false;
        }
    }

    private void tick() {
        long tick = scheduler.currentTick();
        Project p = project.get();
        PluginConfig cfg = p.config();
        for (Player player : Bukkit.getOnlinePlayers()) {
            try {
                tickPlayer(player, p, cfg, tick);
            } catch (RuntimeException e) {
                log.log(Level.WARNING, "HUD tick failed for " + player.getName(), e);
            }
        }
    }

    private void tickPlayer(Player player, Project p, PluginConfig cfg, long tick) {
        UUID id = player.getUniqueId();
        if (!delivery.isCurrent(player)) {
            PlayerHud hud = huds.get(id);
            if (hud != null) {
                hud.clear();
            }
            caches.remove(id);
            return;
        }
        PlayerHud hud = huds.computeIfAbsent(id, k -> new PlayerHud(player, ownership));
        Map<String, LayerCache> cache = caches.computeIfAbsent(id, k -> new HashMap<>());
        Viewport viewport = viewports.of(id);

        // 1. visible layers, highest priority first
        List<HudLayer> layers = new ArrayList<>();
        HudLayer screen = screenLayers.get(id);
        if (screen != null) {
            layers.add(screen);
        }
        for (HudLayer layer : fileLayers) {
            if (layer.visibleTo(player, expr -> test(player, expr))) {
                layers.add(layer);
            }
        }
        Map<String, HudLayer> extras = extraLayers.get(id);
        if (extras != null) {
            layers.addAll(extras.values());
        }
        layers.sort(Comparator.comparingInt(HudLayer::priority).reversed().thenComparing(HudLayer::id));

        // 2. slot assignment
        Map<CarrierSlot, HudLayer> assignment = new TreeMap<>();
        int bossSlots = cfg.hud().bossbarSlots();
        int foreignAbove = conflicts.foreignBossBarsAbove(id);
        int nextBoss = 0;
        boolean exclusive = layers.stream().anyMatch(HudLayer::exclusive);
        for (HudLayer layer : layers) {
            Carrier carrier = resolveCarrier(layer);
            if (exclusive && !layer.exclusive() && carrier == Carrier.BOSSBAR) {
                continue; // a screen owns the top of the screen
            }
            switch (carrier) {
                case BOSSBAR -> {
                    if (nextBoss < bossSlots) {
                        assignment.put(CarrierSlot.bossBar(nextBoss++), layer);
                    }
                }
                case ACTION_BAR -> {
                    if (cfg.hud().actionBar() && !assignment.containsKey(CarrierSlot.ACTION_BAR)
                            && !(conflicts.actionBarForeign(id) && cfg.hud().conflict() != PluginConfig.ConflictStrategy.OVERRIDE)) {
                        assignment.put(CarrierSlot.ACTION_BAR, layer);
                    }
                }
                case TITLE -> {
                    if (cfg.hud().title() && !assignment.containsKey(CarrierSlot.TITLE)
                            && !(conflicts.titleForeign(id) && cfg.hud().conflict() != PluginConfig.ConflictStrategy.OVERRIDE)) {
                        assignment.put(CarrierSlot.TITLE, layer);
                    }
                }
                case SUBTITLE -> {
                    if (cfg.hud().title() && !assignment.containsKey(CarrierSlot.SUBTITLE)) {
                        assignment.put(CarrierSlot.SUBTITLE, layer);
                    }
                }
                case AUTO -> throw new IllegalStateException();
            }
        }

        // 3. render (cached)
        Map<CarrierSlot, GlyphText> desired = new TreeMap<>();
        String packSha = delivery.state(id).sha1();
        for (Map.Entry<CarrierSlot, HudLayer> e : assignment.entrySet()) {
            CarrierSlot slot = e.getKey();
            HudLayer layer = e.getValue();
            LayerCache c = cache.computeIfAbsent(layer.id(), k -> new LayerCache());
            java.util.function.Function<String, ButtonState.Kind> states = elementId ->
                    layer.buttonState(elementId).orElse(ButtonState.Kind.NORMAL);
            List<Element> elements = layer.elements(viewport);
            String signature = PlayerRenderState.frameSignature(elements, p, tick, layer.startTick(player), states) + layer.stateKey();
            int slotIndex = slot.carrier() == Carrier.BOSSBAR ? slot.index() + foreignAbove : slot.index();
            boolean stale = c.renderedTick == Long.MIN_VALUE
                    || tick - c.renderedTick >= Math.max(1, layer.refreshTicks())
                    || !signature.equals(c.signature)
                    || !viewport.equals(c.viewport)
                    || slotIndex != c.slotIndex
                    || !packSha.equals(c.packSha);
            if (stale) {
                CarrierGeometry geometry = geometry(slot, slotIndex, viewport);
                PlayerRenderState state = new PlayerRenderState(player, p, vars, tick, layer.startTick(player), states);
                Renderer.Output out = renderer.render(elements, viewport, geometry, state, layer.source());
                for (Diagnostic d : out.diagnostics()) {
                    logOnce(layer.source() + d.message(), d.display());
                }
                c.text = out.text();
                c.placed = out.placed();
                c.signature = signature;
                c.renderedTick = tick;
                c.viewport = viewport;
                c.slotIndex = slotIndex;
                c.packSha = packSha;
            }
            desired.put(slot, c.text);
        }
        cache.keySet().removeIf(layerId -> assignment.values().stream().noneMatch(l -> l.id().equals(layerId)));

        // 4. diff + send
        hud.apply(desired, tick);
    }

    private static CarrierGeometry geometry(CarrierSlot slot, int slotIndex, Viewport vp) {
        return switch (slot.carrier()) {
            case BOSSBAR -> CarrierGeometry.bossBar(vp, slotIndex);
            case ACTION_BAR -> CarrierGeometry.actionBar(vp);
            case TITLE -> CarrierGeometry.title(vp);
            case SUBTITLE -> CarrierGeometry.subtitle(vp);
            case AUTO -> throw new IllegalStateException();
        };
    }

    /** AUTO: screens → BOSSBAR; HUDs by dominant anchor (top → BOSSBAR, bottom → ACTION_BAR, centre → TITLE). */
    public static Carrier resolveCarrier(HudLayer layer) {
        if (layer.carrier() != Carrier.AUTO) {
            return layer.carrier();
        }
        if (layer.exclusive()) {
            return Carrier.BOSSBAR;
        }
        int top = 0;
        int bottom = 0;
        int center = 0;
        for (Element e : ModelParser.flatten(layer.elements(Viewport.MINIMUM))) {
            Anchor a = e.common().anchor();
            if (a.hy() == 0) {
                top++;
            } else if (a.hy() == 1) {
                bottom++;
            } else {
                center++;
            }
        }
        if (top >= bottom && top >= center) {
            return Carrier.BOSSBAR;
        }
        return bottom >= center ? Carrier.ACTION_BAR : Carrier.TITLE;
    }

    private void logOnce(String key, String message) {
        long now = System.currentTimeMillis();
        Long last = loggedDiagnostics.get(key);
        if (last == null || now - last > 60_000) {
            loggedDiagnostics.put(key, now);
            log.warning(message);
        }
    }

    public Optional<PlayerHud> hud(UUID player) {
        return Optional.ofNullable(huds.get(player));
    }
}
