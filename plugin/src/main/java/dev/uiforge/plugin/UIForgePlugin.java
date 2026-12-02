package dev.uiforge.plugin;

import dev.uiforge.core.Brand;
import dev.uiforge.core.glyph.GlyphLayout;
import dev.uiforge.core.layout.CarrierGeometry;
import dev.uiforge.core.layout.Viewport;
import dev.uiforge.core.model.Hud;
import dev.uiforge.core.model.Screen;
import dev.uiforge.nms.NmsAccess;
import dev.uiforge.plugin.api.UIForgeApi;
import dev.uiforge.plugin.api.UIForgeApiImpl;
import dev.uiforge.plugin.command.RuntimeCommands;
import dev.uiforge.plugin.command.UIForgeCommand;
import dev.uiforge.plugin.config.PluginConfig;
import dev.uiforge.plugin.hud.HudLayer;
import dev.uiforge.plugin.hud.HudManager;
import dev.uiforge.plugin.pack.PackDelivery;
import dev.uiforge.plugin.pack.PackHostRoute;
import dev.uiforge.plugin.pack.PackService;
import dev.uiforge.plugin.player.PlayerDataStore;
import dev.uiforge.plugin.player.PlayerViewports;
import dev.uiforge.plugin.project.Defaults;
import dev.uiforge.plugin.project.Project;
import dev.uiforge.plugin.project.ProjectStore;
import dev.uiforge.plugin.render.Renderer;
import dev.uiforge.plugin.scheduler.BukkitSchedulerAdapter;
import dev.uiforge.plugin.screen.ScreenManager;
import dev.uiforge.plugin.vars.VariableRegistry;
import dev.uiforge.web.WebServer;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.logging.Level;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Plugin entry point: wires project loading, pack building and delivery, the HUD/screen runtime, the web server and
 * the command. Cursor engine (Phase 3), Dialog editor (Phase 4) and the web editor protocol (Phase 5) attach to the
 * services exposed here.
 */
public final class UIForgePlugin extends JavaPlugin {

    private NmsAccess.Probe nmsProbe = new NmsAccess.Probe(false, List.of("not probed"));
    private BukkitSchedulerAdapter scheduler;
    private ProjectStore projectStore;
    private PlayerDataStore playerData;
    private PlayerViewports viewports;
    private VariableRegistry vars;
    private PackService packs;
    private PackDelivery delivery;
    private Renderer renderer;
    private HudManager huds;
    private ScreenManager screens;
    private WebServer webServer;
    private UIForgeCommand command;
    private dev.uiforge.plugin.cursor.CursorEngine cursor;
    private dev.uiforge.plugin.cursor.Calibration calibration;
    private dev.uiforge.plugin.cursor.CursorLab lab;
    private dev.uiforge.plugin.dialog.Dialogs dialogs;
    private dev.uiforge.plugin.editor.EditLocks editLocks;
    private dev.uiforge.web.TokenService tokens;
    private dev.uiforge.plugin.web.WebAuditLog audit;
    private dev.uiforge.plugin.web.PreviewService preview;
    private dev.uiforge.plugin.editor.EditorManager editor;
    private volatile java.util.function.Supplier<String> webLinkSupplier = () -> "The web editor is not running on this server.";

    /** Phase 5 installs the real link generator. */
    public void setWebLinkSupplier(java.util.function.Supplier<String> supplier) {
        this.webLinkSupplier = supplier;
    }

    private String webEditorLinkHint() {
        return webLinkSupplier.get();
    }

    @Override
    public void onEnable() {
        nmsProbe = new NmsAccess(getServer().getClass().getClassLoader()).probe();
        if (nmsProbe.available()) {
            getLogger().info("server internals resolved; packet-level cursor strategies available");
        } else {
            getLogger().warning("some server internals did not resolve; cursor mode is limited to SLOT_GRID:");
            nmsProbe.problems().forEach(p -> getLogger().warning("  - " + p));
        }

        Path dataDir = getDataFolder().toPath();
        try {
            int installed = Defaults.install(dataDir, getClassLoader());
            if (installed > 0) {
                getLogger().info("installed " + installed + " default files into " + dataDir);
            }
        } catch (IOException e) {
            getLogger().log(Level.SEVERE, "could not install default files", e);
        }

        scheduler = new BukkitSchedulerAdapter(this);
        scheduler.start();
        projectStore = new ProjectStore(dataDir, getLogger());
        projectStore.reload();
        playerData = new PlayerDataStore(dataDir, getLogger());
        viewports = new PlayerViewports(playerData, () -> project().config());
        vars = new VariableRegistry();
        packs = new PackService(dataDir, getLogger(), scheduler, this::project);
        delivery = new PackDelivery(getLogger(), packs, () -> project().config());
        renderer = new Renderer(this::project, packs);
        huds = new HudManager(getLogger(), this::project, renderer, delivery, viewports, vars, scheduler);
        screens = new ScreenManager(getLogger(), this::project, huds, delivery, vars, scheduler);

        getServer().getPluginManager().registerEvents(delivery, this);
        getServer().getPluginManager().registerEvents(screens, this);
        huds.start();
        projectStore.onReload(p -> {
            huds.reloadLayers(p);
            screens.onReload(p);
            prerender(p);
            packs.requestRebuild();
        });

        startWebServer(project().config());
        prerender(project());

        // Phase 3: cursor engine. The packet layer needs every server internal to have resolved.
        Optional<dev.uiforge.nms.PacketInterceptor> interceptor = Optional.empty();
        if (nmsProbe.available()) {
            try {
                interceptor = Optional.of(new dev.uiforge.nms.PacketInterceptor(getServer().getClass().getClassLoader()));
            } catch (ReflectiveOperationException | RuntimeException e) {
                getLogger().log(Level.WARNING, "packet interceptor unavailable; cursor limited to SLOT_GRID", e);
            }
        }
        cursor = new dev.uiforge.plugin.cursor.CursorEngine(this, getLogger(), scheduler, this::project, packs, playerData, viewports, interceptor);
        calibration = new dev.uiforge.plugin.cursor.Calibration(getLogger(), playerData, id -> huds.invalidate(id));
        vars.register("calib_step", p -> calibration.stepText(p));
        screens.attachCursor(cursor, calibration);
        dialogs = new dev.uiforge.plugin.dialog.Dialogs();
        getServer().getPluginManager().registerEvents(dialogs, this);
        getServer().getPluginManager().registerEvents(new dev.uiforge.plugin.cursor.CursorListener(cursor,
                (p, elementId) -> screens.clickElement(p, elementId), p -> screens.close(p)), this);
        if (interceptor.isPresent()) {
            var guard = new dev.uiforge.plugin.cursor.PacketConflictGuard(cursor.sinks(), () -> project().config().hud().yieldTicks());
            huds.setConflictGuard(guard, new dev.uiforge.plugin.hud.CarrierOwnership() {
                public void expectBossBarAdd(java.util.UUID id) { cursor.sink(id).ifPresent(dev.uiforge.plugin.cursor.PlayerSink::expectOwnBossBarAdd); }
                public void expectActionBar(java.util.UUID id) { cursor.sink(id).ifPresent(dev.uiforge.plugin.cursor.PlayerSink::expectOwnActionBar); }
                public void expectTitle(java.util.UUID id) { cursor.sink(id).ifPresent(dev.uiforge.plugin.cursor.PlayerSink::expectOwnTitle); }
            });
        }
        cursor.start();
        packs.buildNow();
        lab = new dev.uiforge.plugin.cursor.CursorLab(getLogger(), cursor, scheduler);
        projectStore.onReload(p -> cursor.reload(p));

        // Phase 4: in-game editor.
        editLocks = new dev.uiforge.plugin.editor.EditLocks();
        editor = new dev.uiforge.plugin.editor.EditorManager(getLogger(), this::project, projectStore, screens, huds, cursor, viewports,
                scheduler, editLocks, dialogs, () -> webEditorLinkHint());
        screens.onPointer((p, x, y) -> editor.pointer(p, x, y));
        editor.start();

        // Phase 5: web editor API, live sync and preview.
        PluginConfig cfg = project().config();
        tokens = new dev.uiforge.web.TokenService(cfg.web().tokenTtlSeconds() * 1000L, cfg.web().sessionTtlMinutes() * 60_000L);
        audit = new dev.uiforge.plugin.web.WebAuditLog(dataDir, getLogger(), cfg.web().auditLog());
        preview = new dev.uiforge.plugin.web.PreviewService(screens, huds, packs, delivery, scheduler);
        if (webServer != null) {
            dev.uiforge.plugin.web.EditorSocket socket = new dev.uiforge.plugin.web.EditorSocket(this, tokens, () -> project().config(), audit, preview);
            dev.uiforge.plugin.web.WebApi api = new dev.uiforge.plugin.web.WebApi(this, tokens,
                    new dev.uiforge.web.RateLimiter(cfg.web().requestsPerMinute()), new dev.uiforge.web.RateLimiter(cfg.web().uploadsPerMinute()),
                    audit, socket, preview, () -> project().config());
            dev.uiforge.plugin.web.StaticBundleRoute bundle = new dev.uiforge.plugin.web.StaticBundleRoute(getClassLoader());
            webServer.route(api).route(bundle).webSocket(socket);
            if (!bundle.bundlePresent()) {
                getLogger().warning("web editor bundle is not in the jar (build web-editor/ with npm run build); the API still works");
            }
            setWebLinkSupplier(() -> "Run /" + Brand.ID + " web for a one-time editor link.");
        }

        command = new UIForgeCommand();
        RuntimeCommands.register(command, this);
        dev.uiforge.plugin.cursor.CursorCommands.register(command, this, cursor, lab, calibration, dialogs);
        dev.uiforge.plugin.editor.EditorCommands.register(command, this, editor);
        dev.uiforge.plugin.web.WebCommands.register(command, this, tokens, audit);
        registerCommand(Brand.ID, Brand.NAME + " commands", List.of("uif"), command);

        getServer().getServicesManager().register(UIForgeApi.class,
                new UIForgeApiImpl(screens, delivery, packs, vars, this::reloadProject), this, ServicePriority.Normal);
        getLogger().info(Brand.NAME + " " + getPluginMeta().getVersion() + " enabled");
    }

    @Override
    public void onDisable() {
        if (screens != null) {
            screens.closeAll();
        }
        if (editor != null) {
            editor.stop();
        }
        if (cursor != null) {
            cursor.stop();
        }
        if (huds != null) {
            huds.stop();
        }
        if (webServer != null) {
            webServer.stop();
        }
        if (packs != null) {
            packs.shutdown();
        }
        if (scheduler != null) {
            scheduler.stop();
        }
        getServer().getServicesManager().unregisterAll(this);
        getLogger().info(Brand.NAME + " disabled.");
    }

    private void startWebServer(PluginConfig config) {
        if (!config.web().enabled()) {
            getLogger().warning("web-server.enabled is false: players cannot download the pack unless pack.public-url points at another host");
            return;
        }
        webServer = new WebServer(config.web().settings(), config.web().maxRequestKb() * 1024, getLogger()::info);
        webServer.route(new PackHostRoute(packs));
        try {
            webServer.start();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException e) {
            getLogger().log(Level.SEVERE, "web server failed to start: " + e.getMessage());
            webServer = null;
        }
    }

    /**
     * Lays out every screen and HUD for the default viewport and every online player's viewport so the first pack
     * already contains their glyphs. New combinations found at runtime trigger a debounced rebuild.
     */
    private void prerender(Project p) {
        java.util.Set<Viewport> viewportSet = new java.util.HashSet<>();
        viewportSet.add(viewports.defaultViewport());
        for (Player player : Bukkit.getOnlinePlayers()) {
            viewportSet.add(viewports.of(player.getUniqueId()));
        }
        for (Viewport vp : viewportSet) {
            for (Screen screen : p.screens().values()) {
                CarrierGeometry geometry = screen.carrier() == dev.uiforge.core.model.Carrier.TITLE
                        ? CarrierGeometry.title(vp) : CarrierGeometry.bossBar(vp, 0);
                renderer.render(dev.uiforge.plugin.screen.ScreenSession.withBackground(screen, vp), vp, geometry,
                        GlyphLayout.RenderState.STATIC, "screens/" + screen.id() + ".yml");
            }
            int bossSlot = 0;
            for (Hud hud : p.huds().values()) {
                HudLayer layer = new dev.uiforge.plugin.hud.FileHudLayer(hud, 0);
                CarrierGeometry geometry = switch (HudManager.resolveCarrier(layer)) {
                    case BOSSBAR -> CarrierGeometry.bossBar(vp, Math.min(bossSlot++, Math.max(0, p.config().hud().bossbarSlots() - 1)));
                    case ACTION_BAR -> CarrierGeometry.actionBar(vp);
                    case TITLE -> CarrierGeometry.title(vp);
                    case SUBTITLE -> CarrierGeometry.subtitle(vp);
                    case AUTO -> throw new IllegalStateException();
                };
                renderer.render(layer.elements(vp), vp, geometry, GlyphLayout.RenderState.STATIC, "huds/" + hud.id() + ".yml");
            }
        }
    }

    // --- accessors for commands and later phases -----------------------------------------------------------------

    public Project project() {
        return projectStore.project();
    }

    public Project reloadProject() {
        return projectStore.reload();
    }

    public ProjectStore projectStore() {
        return projectStore;
    }

    public NmsAccess.Probe nmsProbe() {
        return nmsProbe;
    }

    public PackService packs() {
        return packs;
    }

    public PackDelivery delivery() {
        return delivery;
    }

    public ScreenManager screens() {
        return screens;
    }

    public HudManager huds() {
        return huds;
    }

    public Renderer renderer() {
        return renderer;
    }

    public PlayerDataStore playerData() {
        return playerData;
    }

    public PlayerViewports viewports() {
        return viewports;
    }

    public VariableRegistry vars() {
        return vars;
    }

    public BukkitSchedulerAdapter scheduler() {
        return scheduler;
    }

    public UIForgeCommand command() {
        return command;
    }

    public Optional<WebServer> webServer() {
        return Optional.ofNullable(webServer);
    }

    public dev.uiforge.plugin.cursor.CursorEngine cursor() {
        return cursor;
    }

    public dev.uiforge.plugin.dialog.Dialogs dialogs() {
        return dialogs;
    }

    public dev.uiforge.plugin.editor.EditorManager editor() {
        return editor;
    }

    public dev.uiforge.plugin.editor.EditLocks editLocks() {
        return editLocks;
    }

    public dev.uiforge.web.TokenService tokens() {
        return tokens;
    }

    public dev.uiforge.plugin.web.PreviewService preview() {
        return preview;
    }
}
