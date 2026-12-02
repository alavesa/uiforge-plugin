package dev.uiforge.core;

import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.uiforge.core.glyph.GlyphAllocator;
import dev.uiforge.core.glyph.GlyphLayout;
import dev.uiforge.core.glyph.GlyphLock;
import dev.uiforge.core.glyph.ImageInfo;
import dev.uiforge.core.io.YamlToJson;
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
import dev.uiforge.core.model.ModelParser;
import dev.uiforge.core.model.Screen;
import dev.uiforge.core.pack.ImageCodec;
import dev.uiforge.core.smoothing.OneEuroFilter;
import dev.uiforge.core.smoothing.VelocityExtrapolator;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import org.junit.jupiter.api.Test;

/**
 * The main-thread work of one cursor session tick, 50 sessions at once: filter + extrapolate the cursor, lay the
 * example screen out, render it to glyph spans (the part the runtime does when the cursor moved). The target from
 * the brief is 0.3 ms per tick per player; the number is printed and asserted with slack for slow CI machines.
 */
class PerformanceBenchmarkTest {

    @Test
    void fiftySessionsPerTickStayUnderBudget() throws IOException {
        Path project = Path.of(System.getProperty("uiforge.examples"));
        var images = ModelParser.images(YamlToJson.parse(Files.readString(project.resolve("images.yml"))).getAsJsonObject());
        Map<String, ImageInfo> infos = new HashMap<>();
        for (ImageEntry e : images.images().values()) {
            infos.put(e.key(), ImageCodec.decode(e.key(), Files.readAllBytes(project.resolve(e.file())), e.frames()));
        }
        infos.put("uiforge_fill", new ImageInfo("uiforge_fill", 1, 1, Frames.SINGLE, new int[] {0xFFFFFFFF}));
        Screen screen = ModelParser.screen(YamlToJson.parse(Files.readString(project.resolve("screens/main_menu.yml"))).getAsJsonObject());
        GlyphAllocator allocator = new GlyphAllocator(GlyphLock.EMPTY);
        LayoutEngine engine = new LayoutEngine(k -> Optional.ofNullable(infos.get(k)).map(i -> new Size(i.frameWidth(), i.frameHeight())),
                VanillaFontMetrics.INSTANCE, ScaleSteps.DEFAULT);
        GlyphLayout layout = new GlyphLayout(allocator, k -> Optional.ofNullable(infos.get(k)), 255);
        Viewport vp = new Viewport(427, 240, true);
        CarrierGeometry carrier = CarrierGeometry.bossBar(vp, 0);
        int sessions = 50;
        OneEuroFilter[] fx = new OneEuroFilter[sessions];
        OneEuroFilter[] fy = new OneEuroFilter[sessions];
        VelocityExtrapolator[] ex = new VelocityExtrapolator[sessions];
        VelocityExtrapolator[] ey = new VelocityExtrapolator[sessions];
        for (int i = 0; i < sessions; i++) {
            fx[i] = new OneEuroFilter(1, 0.05, 1);
            fy[i] = new OneEuroFilter(1, 0.05, 1);
            ex[i] = new VelocityExtrapolator(32);
            ey[i] = new VelocityExtrapolator(32);
        }
        // warm up
        for (int t = 0; t < 200; t++) {
            tick(screen, engine, layout, carrier, vp, fx, fy, ex, ey, t);
        }
        int ticks = 200;
        long start = System.nanoTime();
        int spans = 0;
        for (int t = 0; t < ticks; t++) {
            spans += tick(screen, engine, layout, carrier, vp, fx, fy, ex, ey, t);
        }
        double msPerTick = (System.nanoTime() - start) / 1e6 / ticks;
        double perPlayer = msPerTick / sessions;
        System.out.printf(Locale.ROOT, "[benchmark] %d sessions: %.3f ms per tick total, %.4f ms per session (%d spans)%n",
                sessions, msPerTick, perPlayer, spans / ticks);
        assertTrue(perPlayer < 1.0, "per-session tick cost " + perPlayer + " ms exceeds 1 ms (target 0.3 ms)");
    }

    private static int tick(Screen screen, LayoutEngine engine, GlyphLayout layout, CarrierGeometry carrier, Viewport vp,
                            OneEuroFilter[] fx, OneEuroFilter[] fy, VelocityExtrapolator[] ex, VelocityExtrapolator[] ey, int t) {
        int spans = 0;
        for (int i = 0; i < fx.length; i++) {
            double rx = 200 + 100 * Math.sin((t + i) / 7.0);
            double ry = 120 + 60 * Math.cos((t + i) / 5.0);
            double sx = fx[i].filter(rx, 0.05);
            double sy = fy[i].filter(ry, 0.05);
            ex[i].sample(sx, 0.05);
            ey[i].sample(sy, 0.05);
            int cx = (int) Math.round(ex[i].predict(0.05));
            int cy = (int) Math.round(ey[i].predict(0.05));
            List<Element> elements = new ArrayList<>(screen.elements());
            elements.add(new Element.Image(new Common("__cursor", Anchor.TOP_LEFT, cx, cy, 1000, true, Optional.empty(), true), "cursor",
                    OptionalInt.empty(), OptionalInt.empty(), 1, 1, Optional.empty(), Optional.empty()));
            var placed = engine.layout(elements, vp, VerticalReference.TOP);
            var result = layout.render(placed, carrier, GlyphLayout.RenderState.STATIC, "bench");
            spans += result.text().spans().size();
        }
        return spans;
    }
}
