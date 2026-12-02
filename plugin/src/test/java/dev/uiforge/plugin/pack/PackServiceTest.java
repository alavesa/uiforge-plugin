package dev.uiforge.plugin.pack;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import dev.uiforge.core.glyph.GlyphLayout;
import dev.uiforge.core.glyph.ImageInfo;
import dev.uiforge.core.layout.CarrierGeometry;
import dev.uiforge.core.layout.LayoutEngine;
import dev.uiforge.core.layout.ScaleSteps;
import dev.uiforge.core.layout.Size;
import dev.uiforge.core.layout.VanillaFontMetrics;
import dev.uiforge.core.layout.VerticalReference;
import dev.uiforge.core.layout.Viewport;
import dev.uiforge.core.model.Anchor;
import dev.uiforge.core.model.Common;
import dev.uiforge.core.model.Element;
import dev.uiforge.core.model.Frames;
import dev.uiforge.core.model.ImageEntry;
import dev.uiforge.core.model.ImageRegistry;
import dev.uiforge.plugin.config.PluginConfig;
import dev.uiforge.plugin.project.Project;
import dev.uiforge.plugin.scheduler.Scheduler;
import dev.uiforge.web.HttpRequest;
import dev.uiforge.web.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.logging.Logger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PackServiceTest {

    /** Runs everything inline, so the test is deterministic. */
    private static final class InlineScheduler implements Scheduler {
        long tick;
        public void runMain(Runnable task) { task.run(); }
        public Task runLater(Runnable task, long delayTicks) { task.run(); return () -> { }; }
        public Task repeat(Runnable task, long delayTicks, long periodTicks) { return () -> { }; }
        public void runAsync(Runnable task) { task.run(); }
        public boolean isMainThread() { return true; }
        public long currentTick() { return tick; }
    }

    private static Project project(Map<String, ImageInfo> images) {
        Map<String, ImageEntry> entries = new java.util.HashMap<>();
        images.forEach((k, v) -> entries.put(k, new ImageEntry(k, "images/" + k + ".png", v.frames(), "")));
        JsonObject cursor = new JsonObject();
        return new Project(PluginConfig.defaults(), new ImageRegistry(entries), images, Map.of(), Map.of(), Map.of(), cursor, List.of());
    }

    @TempDir
    Path dir;

    @Test
    void buildsPersistsLockAndServesOverHttp() throws Exception {
        int[] px = new int[16 * 16];
        java.util.Arrays.fill(px, 0xFFFFFFFF);
        ImageInfo icon = new ImageInfo("icon", 16, 16, Frames.SINGLE, px);
        Project project = project(Map.of("icon", icon));
        InlineScheduler scheduler = new InlineScheduler();
        PackService service = new PackService(dir, Logger.getLogger("test"), scheduler, () -> project);
        List<String> built = new ArrayList<>();
        service.onBuilt(p -> built.add(p.sha1()));

        // Lay out one element so there are requirements, exactly as the renderer does.
        LayoutEngine engine = new LayoutEngine(k -> Optional.of(new Size(16, 16)), VanillaFontMetrics.INSTANCE, ScaleSteps.DEFAULT);
        Viewport vp = new Viewport(320, 180, false);
        Element.Image img = new Element.Image(Common.at("i", Anchor.TOP_CENTER, 0, 10), "icon", OptionalInt.empty(), OptionalInt.empty(),
                1, 1, Optional.empty(), Optional.empty());
        GlyphLayout layout = new GlyphLayout(service.allocator(), k -> Optional.of(icon), 255);
        GlyphLayout.Result result = layout.render(engine.layout(List.of(img), vp, VerticalReference.TOP),
                CarrierGeometry.bossBar(vp, 0), GlyphLayout.RenderState.STATIC, "test");
        service.require(result.requirements());

        assertEquals(1, built.size(), "requirement change triggers a (debounced, here inline) build");
        assertTrue(service.current().isPresent());
        assertTrue(Files.exists(dir.resolve("glyphs.lock.yml")), "lock saved after build");
        service.require(result.requirements());
        assertEquals(1, built.size(), "same requirements: no rebuild");

        // Contributions are merged; ours cannot be overridden.
        service.contribute(new PackContribution("other", Map.of("assets/other/font/x.json", "{}".getBytes())));
        assertEquals(2, built.size());
        service.contribute(new PackContribution("evil", Map.of("assets/uiforge/font/ui.json", "{}".getBytes())));
        assertEquals(2, built.size(), "a colliding contribution is an error: pack unchanged, previous stays current");
        assertTrue(service.lastDiagnostics().stream().anyMatch(d -> d.message().contains("collides")));
        service.removeContribution("evil");

        // HTTP route
        PackHostRoute route = new PackHostRoute(service);
        String sha = service.current().orElseThrow().sha1();
        HttpResponse ok = route.handle(get("/pack/" + sha + ".zip")).orElseThrow();
        assertEquals(200, ok.status());
        assertEquals("application/zip", ok.headers().get("Content-Type"));
        assertTrue(ok.headers().get("Cache-Control").contains("immutable"));
        assertEquals(200, route.handle(get("/pack/current.zip")).orElseThrow().status());
        assertEquals(404, route.handle(get("/pack/" + "0".repeat(40) + ".zip")).orElseThrow().status());
        assertEquals(404, route.handle(get("/pack/../etc.zip")).orElseThrow().status());
        assertTrue(route.handle(get("/other")).isEmpty());
        assertEquals(405, route.handle(new HttpRequest("POST", "/pack/current.zip", Map.of(), Map.of(), new byte[0], null)).orElseThrow().status());
        assertFalse(service.isBuilding());

        // Reloading the lock gives the same code points.
        PackService again = new PackService(dir, Logger.getLogger("test"), scheduler, () -> project);
        assertEquals(service.allocator().glyphs(), again.allocator().glyphs());
    }

    private static HttpRequest get(String path) {
        return new HttpRequest("GET", path, Map.of(), Map.of(), new byte[0], null);
    }
}
