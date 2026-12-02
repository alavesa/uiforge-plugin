package dev.uiforge.core.layout;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.uiforge.core.model.Anchor;
import dev.uiforge.core.model.Common;
import dev.uiforge.core.model.Element;
import dev.uiforge.core.model.TextStyle;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import org.junit.jupiter.api.Test;

/**
 * Shared contract with the web editor's layout port: {@code schema/layout-vectors.json} holds inputs and the
 * positions the Java engine computes. The TypeScript layout must reproduce them (web-editor/tests/layout.test.ts).
 * Regenerate with {@code -Duiforge.regenerateVectors=true} after an intentional layout change.
 */
class LayoutVectorsTest {

    private static final ImageSizes SIZES = key -> switch (key) {
        case "panel" -> Optional.of(new Size(160, 90));
        case "icon" -> Optional.of(new Size(16, 16));
        case "strip" -> Optional.of(new Size(16, 16));
        default -> Optional.empty();
    };

    private static JsonObject element(Element e) {
        JsonObject o = new JsonObject();
        o.addProperty("id", e.id());
        o.addProperty("anchor", e.common().anchor().name());
        o.addProperty("x", e.common().x());
        o.addProperty("y", e.common().y());
        o.addProperty("z", e.common().z());
        switch (e) {
            case Element.Image img -> {
                o.addProperty("type", "image");
                o.addProperty("image", img.image());
                img.width().ifPresent(w -> o.addProperty("width", w));
                img.height().ifPresent(h -> o.addProperty("height", h));
                o.addProperty("scale", img.scale());
            }
            case Element.Text t -> {
                o.addProperty("type", "text");
                o.addProperty("text", t.style().text());
                o.addProperty("bold", t.style().bold());
                o.addProperty("align", t.style().align().name().toLowerCase(java.util.Locale.ROOT));
            }
            case Element.Button b -> {
                o.addProperty("type", "button");
                o.addProperty("width", b.width());
                o.addProperty("height", b.height());
            }
            case Element.Group g -> {
                o.addProperty("type", "group");
                JsonArray children = new JsonArray();
                g.children().forEach(c -> children.add(element(c)));
                o.add("children", children);
            }
            case Element.Slot s -> {
                o.addProperty("type", "slot");
                o.addProperty("slot", s.slot());
            }
        }
        return o;
    }

    private static Element.Image image(String id, Anchor a, int x, int y, String img, double scale, OptionalInt w, OptionalInt h) {
        return new Element.Image(Common.at(id, a, x, y), img, w, h, scale, 1, Optional.empty(), Optional.empty());
    }

    private static Element.Text text(String id, Anchor a, int x, int y, String text, boolean bold, TextStyle.Align align) {
        return new Element.Text(Common.at(id, a, x, y), new TextStyle(text, TextStyle.DEFAULT_FONT, dev.uiforge.core.model.Rgb.WHITE,
                false, Optional.empty(), bold, false, align, OptionalInt.empty()));
    }

    static List<Element> cases() {
        List<Element> out = new ArrayList<>();
        int i = 0;
        for (Anchor a : Anchor.values()) {
            out.add(image("img" + i++, a, 7, -3, "panel", 1, OptionalInt.empty(), OptionalInt.empty()));
            out.add(image("icon" + i++, a, -12, 12, "icon", 1.4, OptionalInt.empty(), OptionalInt.empty()));
            out.add(text("txt" + i++, a, 0, 5, "Hello, world! @~", false, TextStyle.Align.CENTER));
        }
        out.add(image("w", Anchor.TOP_LEFT, 0, 0, "panel", 1, OptionalInt.of(80), OptionalInt.empty()));
        out.add(image("h", Anchor.TOP_LEFT, 0, 0, "panel", 1, OptionalInt.empty(), OptionalInt.of(30)));
        out.add(image("wh", Anchor.TOP_LEFT, 0, 0, "panel", 1, OptionalInt.of(10), OptionalInt.of(99)));
        out.add(image("q", Anchor.CENTER, 0, 0, "icon", 0.7, OptionalInt.empty(), OptionalInt.empty()));
        out.add(text("left", Anchor.TOP_LEFT, 5, 5, "iIl!.,", false, TextStyle.Align.LEFT));
        out.add(text("right", Anchor.TOP_RIGHT, -5, 5, "Wide text", true, TextStyle.Align.RIGHT));
        out.add(new Element.Button(Common.at("btn", Anchor.BOTTOM_CENTER, 3, -20), Optional.empty(), 96, 20, 1, 1, Optional.empty(),
                Optional.empty(), java.util.Map.of(), Optional.empty(), Optional.empty(), dev.uiforge.core.model.Actions.EMPTY));
        out.add(new Element.Group(new Common("grp", Anchor.BOTTOM_LEFT, 20, -20, 5, true, Optional.empty(), false), List.of(
                image("gc1", Anchor.CENTER, 10, 0, "icon", 1, OptionalInt.empty(), OptionalInt.empty()),
                text("gc2", Anchor.TOP_LEFT, 0, 10, "child", false, TextStyle.Align.LEFT),
                new Element.Group(new Common("grp2", Anchor.CENTER, -4, -4, 1, true, Optional.empty(), false), List.of(
                        image("gc3", Anchor.BOTTOM_RIGHT, 0, 0, "icon", 2, OptionalInt.empty(), OptionalInt.empty()))))));
        out.add(new Element.Slot(Common.at("slot", Anchor.CENTER, 0, 0), 4, Optional.empty(), dev.uiforge.core.model.Actions.EMPTY));
        return out;
    }

    static JsonObject generate() {
        LayoutEngine engine = new LayoutEngine(SIZES, VanillaFontMetrics.INSTANCE, ScaleSteps.DEFAULT);
        JsonObject root = new JsonObject();
        JsonObject images = new JsonObject();
        for (String k : new String[] {"panel", "icon", "strip"}) {
            Size s = SIZES.frameSize(k).orElseThrow();
            JsonObject sz = new JsonObject();
            sz.addProperty("width", s.width());
            sz.addProperty("height", s.height());
            images.add(k, sz);
        }
        root.add("images", images);
        JsonArray steps = new JsonArray();
        ScaleSteps.DEFAULT.steps().forEach(steps::add);
        root.add("scaleSteps", steps);
        JsonArray elements = new JsonArray();
        cases().forEach(e -> elements.add(element(e)));
        root.add("elements", elements);
        JsonArray runs = new JsonArray();
        int[][] viewports = {{320, 180}, {427, 240}, {480, 270}, {960, 540}, {1920, 1080}};
        for (int[] vp : viewports) {
            for (VerticalReference vref : VerticalReference.values()) {
                Viewport viewport = new Viewport(vp[0], vp[1], true);
                JsonObject run = new JsonObject();
                run.addProperty("width", vp[0]);
                run.addProperty("height", vp[1]);
                run.addProperty("vertical", vref.name());
                JsonArray placed = new JsonArray();
                for (Placed p : engine.layout(cases(), viewport, vref)) {
                    JsonObject o = new JsonObject();
                    o.addProperty("id", p.element().id());
                    o.addProperty("x", p.x());
                    o.addProperty("y", p.y());
                    o.addProperty("w", p.width());
                    o.addProperty("h", p.height());
                    o.addProperty("z", p.z());
                    o.addProperty("exactX", p.exactX());
                    o.addProperty("exactY", p.exactY());
                    o.addProperty("scale", p.scale());
                    placed.add(o);
                }
                run.add("placed", placed);
                runs.add(run);
            }
        }
        root.add("runs", runs);
        return root;
    }

    @Test
    void committedVectorsMatchTheEngine() throws IOException {
        Path file = Path.of(System.getProperty("uiforge.schemaDir"), "layout-vectors.json");
        JsonObject generated = generate();
        String text = new GsonBuilder().setPrettyPrinting().create().toJson(generated) + "\n";
        if (Boolean.getBoolean("uiforge.regenerateVectors") || !Files.exists(file)) {
            Files.writeString(file, text, StandardCharsets.UTF_8);
        }
        JsonObject committed = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
        assertEquals(committed, generated, "schema/layout-vectors.json is stale: rerun with -Duiforge.regenerateVectors=true");
    }
}
