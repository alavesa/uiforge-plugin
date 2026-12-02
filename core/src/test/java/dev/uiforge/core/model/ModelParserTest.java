package dev.uiforge.core.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.uiforge.core.io.YamlToJson;
import dev.uiforge.core.schema.ProjectLayout;
import dev.uiforge.core.schema.UiForgeSchema;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ModelParserTest {

    private static final Path PROJECT = Path.of(System.getProperty("uiforge.examples"));

    private static JsonObject load(String rel) throws IOException {
        JsonObject o = YamlToJson.parse(Files.readString(PROJECT.resolve(rel))).getAsJsonObject();
        assertTrue(UiForgeSchema.validator().validate(o, ProjectLayout.of(rel).orElseThrow().ref()).isEmpty());
        return o;
    }

    @Test
    void parsesTheExampleScreen() throws IOException {
        Screen screen = ModelParser.screen(load("screens/main_menu.yml"));
        assertEquals("main_menu", screen.id());
        assertEquals(Canvas.DEFAULT, screen.canvas());
        assertEquals(Carrier.AUTO, screen.carrier());
        assertEquals("panel_bg", screen.background().orElseThrow().image().orElseThrow());
        assertEquals(Screen.CloseKey.SWAP_HAND, screen.closeKey());
        assertEquals(1.4f, screen.openSound().orElseThrow().pitch());
        List<Element> flat = ModelParser.flatten(screen.elements());
        assertEquals(9, flat.size(), "7 top-level + 2 group children");
        Element.Button play = (Element.Button) flat.stream().filter(e -> e.id().equals("play")).findFirst().orElseThrow();
        assertEquals(96, play.width());
        assertEquals("btn_hover", play.state(ButtonState.Kind.HOVER).image().orElseThrow());
        assertEquals(1.6f, play.state(ButtonState.Kind.HOVER).sound().orElseThrow().pitch());
        assertEquals(Rgb.parse("#777777"), play.state(ButtonState.Kind.DISABLED).tint().orElseThrow());
        assertEquals(3, play.actions().click().size());
        assertInstanceOf(Action.Sound.class, play.actions().click().get(0));
        assertEquals(new Action.Command("warp lobby"), play.actions().click().get(1));
        assertEquals(new Action.Close(), play.actions().click().get(2));
        assertEquals("!var('maintenance')", play.enabledIf().orElseThrow());
        Element.Image spinner = (Element.Image) flat.stream().filter(e -> e.id().equals("spinner")).findFirst().orElseThrow();
        assertEquals(Anchor.BOTTOM_RIGHT, spinner.common().anchor());
        assertEquals(2, spinner.animation().orElseThrow().ticksPerFrame());
        assertEquals(Set.of("logo", "btn_normal", "btn_hover", "btn_pressed", "spinner", "dot"),
                ModelParser.referencedImages(screen.elements()));
    }

    @Test
    void parsesHudImagesLangAndPackSettings() throws IOException {
        Hud hud = ModelParser.hud(load("huds/status.yml"));
        assertEquals(Carrier.BOSSBAR, hud.carrier());
        assertEquals(120, hud.priority());
        assertEquals(10, hud.refreshTicks());
        ImageRegistry images = ModelParser.images(load("images.yml"));
        assertEquals(8, images.images().size());
        assertEquals(8, images.get("spinner").orElseThrow().frames().count());
        assertEquals(Frames.SINGLE, images.get("dot").orElseThrow().frames());
        LangTable lang = ModelParser.lang(load("lang/en.yml"));
        assertEquals("Play", lang.get("menu.play").orElseThrow());
        PackSettings pack = ModelParser.packSettings(load("config.yml"));
        assertEquals(4000, pack.maxProviders());
        assertEquals(List.of(0.25, 0.5, 0.75, 1.0, 1.5, 2.0, 3.0, 4.0), pack.scaleSteps());
        assertEquals(PackSettings.DEFAULTS, ModelParser.packSettings(new JsonObject()));
    }

    @Test
    void semanticCheckerFindsUnknownImagesAndScreens() throws IOException {
        Screen screen = ModelParser.screen(load("screens/main_menu.yml"));
        ImageRegistry images = ModelParser.images(load("images.yml"));
        List<SemanticChecker.Problem> problems = SemanticChecker.checkScreen(screen, "screens/main_menu.yml", images, Set.of("main_menu"));
        assertEquals(1, problems.stream().filter(p -> p.severity() == SemanticChecker.Problem.Severity.ERROR).count(), problems.toString());
        assertTrue(problems.get(0).message().contains("unknown screen 'shop'"));
        List<SemanticChecker.Problem> ok = SemanticChecker.checkScreen(screen, "s", images, Set.of("main_menu", "shop"));
        assertTrue(ok.stream().noneMatch(p -> p.severity() == SemanticChecker.Problem.Severity.ERROR), ok.toString());
        List<SemanticChecker.Problem> noImages = SemanticChecker.checkScreen(screen, "s", ImageRegistry.EMPTY, Set.of("shop"));
        assertTrue(noImages.stream().anyMatch(p -> p.message().contains("unknown image 'panel_bg'")));
    }

    @Test
    void duplicateIdsAreRejected() {
        JsonObject o = JsonParser.parseString("{\"schema\":1,\"type\":\"screen\",\"id\":\"s\",\"elements\":["
                + "{\"id\":\"a\",\"type\":\"text\",\"text\":\"x\"},{\"id\":\"a\",\"type\":\"text\",\"text\":\"y\"}]}").getAsJsonObject();
        ModelException ex = assertThrows(ModelException.class, () -> ModelParser.screen(o));
        assertEquals("/elements/1/id", ex.path());
    }

    @Test
    void animationFrameMath() {
        Animation loop = new Animation(2, true, 0);
        assertEquals(0, loop.frameAt(0, 8));
        assertEquals(0, loop.frameAt(1, 8));
        assertEquals(1, loop.frameAt(2, 8));
        assertEquals(7, loop.frameAt(15, 8));
        assertEquals(0, loop.frameAt(16, 8));
        Animation once = new Animation(1, false, 2);
        assertEquals(2, once.frameAt(0, 4));
        assertEquals(3, once.frameAt(99, 4));
    }

    @Test
    void colourParsing() {
        assertEquals(0xFF6B6B, Rgb.parse("#FF6B6B").rgb());
        assertEquals("#FF6B6B", Rgb.parse("#ff6b6b").toHex());
        assertEquals(0, Argb.parse("#00000000").argb());
        assertEquals(0x80, Argb.parse("#80FFFFFF").alpha());
        assertThrows(IllegalArgumentException.class, () -> Rgb.parse("FF6B6B"));
    }
}
