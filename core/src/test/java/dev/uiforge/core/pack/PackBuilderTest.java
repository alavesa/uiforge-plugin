package dev.uiforge.core.pack;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.uiforge.core.Brand;
import dev.uiforge.core.glyph.GlyphAllocator;
import dev.uiforge.core.glyph.GlyphKey;
import dev.uiforge.core.glyph.GlyphLayout;
import dev.uiforge.core.glyph.GlyphLock;
import dev.uiforge.core.glyph.ImageInfo;
import dev.uiforge.core.io.YamlToJson;
import dev.uiforge.core.layout.CarrierGeometry;
import dev.uiforge.core.layout.LayoutEngine;
import dev.uiforge.core.layout.Placed;
import dev.uiforge.core.layout.ScaleSteps;
import dev.uiforge.core.layout.Size;
import dev.uiforge.core.layout.VanillaFontMetrics;
import dev.uiforge.core.layout.VerticalReference;
import dev.uiforge.core.layout.Viewport;
import dev.uiforge.core.model.ImageEntry;
import dev.uiforge.core.model.ImageRegistry;
import dev.uiforge.core.model.ModelParser;
import dev.uiforge.core.model.PackSettings;
import dev.uiforge.core.model.Screen;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.junit.jupiter.api.Test;

/** End to end: example project -> layout -> glyph layout -> pack bytes. */
class PackBuilderTest {

    private static final Path PROJECT = Path.of(System.getProperty("uiforge.examples"));

    private record Built(PackSpec spec, BuiltPack pack, GlyphLayout.Result screenResult) { }

    private static Built buildExample(GlyphLock lock, PackSettings settings, boolean hideBossBar) throws IOException {
        JsonObject imagesDoc = YamlToJson.parse(Files.readString(PROJECT.resolve("images.yml"))).getAsJsonObject();
        ImageRegistry registry = ModelParser.images(imagesDoc);
        Map<String, ImageInfo> images = new HashMap<>();
        for (ImageEntry e : registry.images().values()) {
            images.put(e.key(), ImageCodec.decode(e.key(), Files.readAllBytes(PROJECT.resolve(e.file())), e.frames()));
        }
        Screen screen = ModelParser.screen(YamlToJson.parse(Files.readString(PROJECT.resolve("screens/main_menu.yml"))).getAsJsonObject());
        GlyphAllocator allocator = new GlyphAllocator(lock);
        LayoutEngine engine = new LayoutEngine(k -> Optional.ofNullable(images.get(k)).map(i -> new Size(i.frameWidth(), i.frameHeight())),
                VanillaFontMetrics.INSTANCE, new ScaleSteps(settings.scaleSteps()));
        Viewport vp = Viewport.forWindow(1280, 720, 0);
        List<Placed> placed = engine.layout(screen.elements(), vp, VerticalReference.TOP);
        GlyphLayout layout = new GlyphLayout(allocator, k -> Optional.ofNullable(images.get(k)), settings.maxGlyphHeight());
        GlyphLayout.Result result = layout.render(placed, CarrierGeometry.bossBar(vp, 0), GlyphLayout.RenderState.STATIC, "screens/main_menu.yml");
        assertFalse(result.hasErrors(), result.diagnostics().toString());
        PackSpec spec = new PackSpec(Brand.NAMESPACE, "test pack", images, result.requirements(), allocator, settings, hideBossBar);
        return new Built(spec, PackBuilder.build(spec), result);
    }

    private static Map<String, byte[]> unzip(byte[] zip) throws IOException {
        Map<String, byte[]> out = new TreeMap<>();
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(zip))) {
            ZipEntry e;
            while ((e = in.getNextEntry()) != null) {
                out.put(e.getName(), in.readAllBytes());
            }
        }
        return out;
    }

    @Test
    void buildsTheExampleProjectIntoAValidPack() throws IOException {
        Built built = buildExample(GlyphLock.EMPTY, PackSettings.DEFAULTS, true);
        Map<String, byte[]> entries = unzip(built.pack().zip());
        String ns = Brand.NAMESPACE;
        assertTrue(entries.containsKey("pack.mcmeta"));
        assertTrue(entries.containsKey("assets/" + ns + "/font/ui.json"));
        assertTrue(entries.containsKey("assets/" + ns + "/font/space.json"));
        assertTrue(entries.containsKey("assets/" + ns + "/items/cursor_hand.json"));
        assertTrue(entries.containsKey("assets/" + ns + "/textures/font/btn_normal.png"));
        assertTrue(entries.containsKey("assets/minecraft/textures/gui/sprites/boss_bar/pink_background.png"));
        assertFalse(entries.containsKey("assets/" + ns + "/textures/font/panel_bg.png"), "background is not an element: not needed");

        JsonObject mcmeta = JsonParser.parseString(new String(entries.get("pack.mcmeta"), StandardCharsets.UTF_8)).getAsJsonObject();
        assertEquals(97, mcmeta.getAsJsonObject("pack").get("pack_format").getAsInt());
        assertEquals(97, mcmeta.getAsJsonObject("pack").getAsJsonArray("min_format").get(0).getAsInt());

        JsonObject ui = JsonParser.parseString(new String(entries.get("assets/" + ns + "/font/ui.json"), StandardCharsets.UTF_8)).getAsJsonObject();
        JsonArray providers = ui.getAsJsonArray("providers");
        assertEquals(built.pack().stats().providers(), providers.size());
        for (var p : providers) {
            JsonObject provider = p.getAsJsonObject();
            assertEquals("bitmap", provider.get("type").getAsString());
            assertTrue(provider.get("ascent").getAsInt() <= provider.get("height").getAsInt(), "client rejects ascent > height");
            assertTrue(provider.get("height").getAsInt() <= 255);
            assertTrue(provider.get("file").getAsString().startsWith(ns + ":font/"));
            JsonArray chars = provider.getAsJsonArray("chars");
            int cols = chars.get(0).getAsString().codePointCount(0, chars.get(0).getAsString().length());
            for (var row : chars) {
                assertEquals(cols, row.getAsString().codePointCount(0, row.getAsString().length()), "rectangular grid");
            }
        }
        // the spinner strip provider has 8 rows, one per frame; only frame 0 is used in a static render
        boolean spinnerProvider = false;
        for (var p : providers) {
            if (p.getAsJsonObject().get("file").getAsString().endsWith("spinner.png")) {
                spinnerProvider = true;
                assertEquals(8, p.getAsJsonObject().getAsJsonArray("chars").size());
            }
        }
        assertTrue(spinnerProvider);

        String uiText = new String(entries.get("assets/" + ns + "/font/ui.json"), StandardCharsets.US_ASCII);
        assertTrue(uiText.chars().allMatch(c -> c < 0x7F), "font json is pure ASCII (escaped code points)");

        JsonObject space = JsonParser.parseString(new String(entries.get("assets/" + ns + "/font/space.json"), StandardCharsets.UTF_8)).getAsJsonObject();
        JsonObject advances = space.getAsJsonArray("providers").get(0).getAsJsonObject().getAsJsonObject("advances");
        assertEquals(built.pack().stats().spaces(), advances.size());
        assertTrue(advances.entrySet().stream().anyMatch(e -> e.getValue().getAsDouble() < 0), "negative advances exist");

        assertTrue(entries.keySet().stream().anyMatch(k -> k.startsWith("assets/" + ns + "/font/text/a")), "positioned text fonts");
        JsonObject item = JsonParser.parseString(new String(entries.get("assets/" + ns + "/items/cursor_hand.json"), StandardCharsets.UTF_8)).getAsJsonObject();
        assertEquals("minecraft:empty", item.getAsJsonObject("model").get("type").getAsString());
        assertEquals(40, built.pack().sha1().length());
        assertTrue(built.pack().stats().bytes() < 200_000, "example pack stays small: " + built.pack().stats().bytes());
    }

    @Test
    void outputIsByteIdenticalAcrossBuildsAndLockReloads() throws IOException {
        Built first = buildExample(GlyphLock.EMPTY, PackSettings.DEFAULTS, false);
        GlyphLock lock = first.spec().allocator().snapshot();
        Built second = buildExample(lock, PackSettings.DEFAULTS, false);
        assertArrayEquals(first.pack().zip(), second.pack().zip());
        assertEquals(first.pack().sha1(), second.pack().sha1());
        // Export the lock so examples/project/glyphs.lock.yml can be refreshed from a real build (see examples/README).
        Path out = Path.of(System.getProperty("uiforge.buildDir"), "example-glyphs.lock.yml");
        dev.uiforge.core.io.YamlIo.write(out, lock.toJson(),
                "GENERATED by the pack builder. Do not edit. Keys are <image>@<height>@<ascent>#<frame>[~<opacity>].\n"
                + "Codepoints start in the Private Use Area (U+E000) and continue into plane 15 when it is full.\n"
                + "Allocation is append-only, so adding images never changes existing glyphs.");
        assertEquals(first.screenResult().text(), second.screenResult().text(), "same lock => same payload strings");
    }

    @Test
    void limitsProduceNamedErrors() throws IOException {
        // the static example renders 6 providers (logo, 3 button heights, spinner, dot); 7 is a warning threshold
        assertTrue(buildExample(GlyphLock.EMPTY, new PackSettings(100, 7, 255, PackSettings.DEFAULTS.scaleSteps(), true), false)
                .pack().warnings().stream().anyMatch(w -> w.message().contains("approaching")));
        PackSettings tiny = new PackSettings(100, 4, 255, PackSettings.DEFAULTS.scaleSteps(), true);
        PackBuildException ex = assertThrows(PackBuildException.class, () -> buildExample(GlyphLock.EMPTY, tiny, false));
        assertTrue(ex.getMessage().contains("max-providers"), ex.getMessage());
        PackSettings small = new PackSettings(1, 4000, 255, PackSettings.DEFAULTS.scaleSteps(), true);
        // 1 MB is plenty for the example, so this must still build.
        assertTrue(buildExample(GlyphLock.EMPTY, small, false).pack().stats().bytes() > 0);
    }

    @Test
    void unknownGlyphImageIsAnError() {
        GlyphAllocator allocator = new GlyphAllocator(GlyphLock.EMPTY);
        GlyphKey key = GlyphKey.of("ghost", 8, 7, 0);
        allocator.glyph(key);
        GlyphLayout.Requirements req = GlyphLayout.Requirements.empty();
        req.glyphs().add(key);
        PackSpec spec = new PackSpec("ns", "d", Map.of(), req, allocator, PackSettings.DEFAULTS, false);
        PackBuildException ex = assertThrows(PackBuildException.class, () -> PackBuilder.build(spec));
        assertTrue(ex.getMessage().contains("ghost"));
    }
}
