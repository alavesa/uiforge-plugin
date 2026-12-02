package dev.uiforge.core.model;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;

/**
 * Converts schema-validated JSON (from YAML or from the web editor) into the typed model. Callers validate with
 * {@code UiForgeSchema.validator()} first; this class only applies defaults and the semantic checks a schema cannot
 * express (duplicate ids). Image references are checked separately by {@link SemanticChecker}, because the registry
 * may be loaded after the screens.
 */
public final class ModelParser {

    private ModelParser() {
    }

    public static Screen screen(JsonObject o) {
        List<Element> elements = elements(o, "/elements");
        checkUniqueIds(elements, "/elements");
        Optional<Background> background = Json.optObj(o, "background").map(b -> new Background(
                Json.optStr(b, "image"), Json.optStr(b, "color").map(Argb::parse), Json.bool(b, "opaque", true)));
        Optional<JsonObject> cursor = Json.optObj(o, "cursor");
        return new Screen(
                o.get("id").getAsString(),
                Json.optStr(o, "title"),
                canvas(o),
                Json.enumValue(o, "carrier", Carrier.class, Carrier.AUTO),
                background,
                cursor.map(c -> Json.enumValue(c, "start", Screen.CursorStart.class, Screen.CursorStart.CENTER))
                        .orElse(Screen.CursorStart.CENTER),
                cursor.flatMap(c -> Json.optStr(c, "image")),
                Json.enumValue(o, "close-key", Screen.CloseKey.class, Screen.CloseKey.SWAP_HAND),
                Json.optObj(o, "open-sound").map(ModelParser::sound),
                Json.optObj(o, "close-sound").map(ModelParser::sound),
                Json.optStr(o, "permission"),
                elements);
    }

    public static Hud hud(JsonObject o) {
        List<Element> elements = elements(o, "/elements");
        checkUniqueIds(elements, "/elements");
        return new Hud(
                o.get("id").getAsString(),
                Json.enumValue(o, "carrier", Carrier.class, Carrier.AUTO),
                Json.integer(o, "priority", 100),
                Json.integer(o, "refresh-ticks", 20),
                Json.optStr(o, "visible-if"),
                Json.optStr(o, "permission"),
                canvas(o),
                elements);
    }

    public static ImageRegistry images(JsonObject o) {
        Map<String, ImageEntry> out = new HashMap<>();
        JsonObject images = o.getAsJsonObject("images");
        for (Map.Entry<String, JsonElement> e : images.entrySet()) {
            JsonObject entry = e.getValue().getAsJsonObject();
            Frames frames = Json.optObj(entry, "frames")
                    .map(f -> new Frames(f.get("count").getAsInt(),
                            Json.enumValue(f, "direction", Frames.Direction.class, Frames.Direction.VERTICAL)))
                    .orElse(Frames.SINGLE);
            out.put(e.getKey(), new ImageEntry(e.getKey(), entry.get("file").getAsString(), frames,
                    Json.str(entry, "description", "")));
        }
        return new ImageRegistry(out);
    }

    public static LangTable lang(JsonObject o) {
        Map<String, String> strings = new HashMap<>();
        for (Map.Entry<String, JsonElement> e : o.getAsJsonObject("strings").entrySet()) {
            strings.put(e.getKey(), e.getValue().getAsString());
        }
        return new LangTable(strings);
    }

    /** Parses the {@code pack} section of a config document (defaults for anything missing). */
    public static PackSettings packSettings(JsonObject config) {
        Optional<JsonObject> pack = Json.optObj(config, "pack");
        if (pack.isEmpty()) {
            return PackSettings.DEFAULTS;
        }
        JsonObject p = pack.get();
        List<Double> steps = new ArrayList<>();
        for (JsonElement e : Json.list(p, "scale-steps")) {
            steps.add(e.getAsDouble());
        }
        if (steps.isEmpty()) {
            steps = PackSettings.DEFAULTS.scaleSteps();
        }
        return new PackSettings(
                Json.integer(p, "max-size-mb", PackSettings.DEFAULTS.maxSizeMb()),
                Json.integer(p, "max-providers", PackSettings.DEFAULTS.maxProviders()),
                Json.integer(p, "max-glyph-height", PackSettings.DEFAULTS.maxGlyphHeight()),
                steps,
                Json.bool(p, "merge-fonts", true));
    }

    // --- elements --------------------------------------------------------------------------------------------------

    private static Canvas canvas(JsonObject o) {
        return Json.optObj(o, "canvas")
                .map(c -> new Canvas(Json.integer(c, "width", Canvas.DEFAULT.width()),
                        Json.integer(c, "height", Canvas.DEFAULT.height())))
                .orElse(Canvas.DEFAULT);
    }

    private static List<Element> elements(JsonObject owner, String path) {
        List<Element> out = new ArrayList<>();
        int i = 0;
        for (JsonElement e : Json.list(owner, "elements")) {
            out.add(element(e.getAsJsonObject(), path + "/" + i++));
        }
        return out;
    }

    public static Element element(JsonObject o, String path) {
        Common common = new Common(
                o.get("id").getAsString(),
                Json.enumValue(o, "anchor", Anchor.class, Anchor.CENTER),
                Json.integer(o, "x", 0),
                Json.integer(o, "y", 0),
                Json.integer(o, "z", 0),
                Json.bool(o, "visible", true),
                Json.optStr(o, "visible-if"),
                Json.bool(o, "locked", false));
        String type = o.get("type").getAsString();
        return switch (type) {
            case "image" -> new Element.Image(common, o.get("image").getAsString(), Json.optInt(o, "width"),
                    Json.optInt(o, "height"), Json.dbl(o, "scale", 1.0), Json.dbl(o, "opacity", 1.0),
                    Json.optStr(o, "tint").map(Rgb::parse), Json.optObj(o, "animation").map(ModelParser::animation));
            case "text" -> new Element.Text(common, textStyle(o));
            case "button" -> {
                Map<ButtonState.Kind, ButtonState> states = new EnumMap<>(ButtonState.Kind.class);
                Json.optObj(o, "states").ifPresent(s -> {
                    Json.optObj(s, "hover").ifPresent(h -> states.put(ButtonState.Kind.HOVER, buttonState(h)));
                    Json.optObj(s, "pressed").ifPresent(h -> states.put(ButtonState.Kind.PRESSED, buttonState(h)));
                    Json.optObj(s, "disabled").ifPresent(h -> states.put(ButtonState.Kind.DISABLED, buttonState(h)));
                });
                yield new Element.Button(common, Json.optStr(o, "image"), o.get("width").getAsInt(),
                        o.get("height").getAsInt(), Json.dbl(o, "scale", 1.0), Json.dbl(o, "opacity", 1.0),
                        Json.optStr(o, "tint").map(Rgb::parse), Json.optObj(o, "label").map(ModelParser::textStyle),
                        states, Json.optStr(o, "enabled-if"), Json.optStr(o, "permission"),
                        actions(Json.optObj(o, "actions")));
            }
            case "slot" -> new Element.Slot(common, o.get("slot").getAsInt(),
                    Json.optObj(o, "item").map(ModelParser::slotItem), actions(Json.optObj(o, "actions")));
            case "group" -> {
                List<Element> children = new ArrayList<>();
                int i = 0;
                for (JsonElement c : Json.list(o, "children")) {
                    children.add(element(c.getAsJsonObject(), path + "/children/" + i++));
                }
                checkUniqueIds(children, path + "/children");
                yield new Element.Group(common, children);
            }
            default -> throw new ModelException(path + "/type", "unknown element type " + type);
        };
    }

    static TextStyle textStyle(JsonObject o) {
        return new TextStyle(
                o.get("text").getAsString(),
                Json.str(o, "font", TextStyle.DEFAULT_FONT),
                Json.optStr(o, "color").map(Rgb::parse).orElse(Rgb.WHITE),
                Json.bool(o, "shadow", false),
                Json.optStr(o, "shadow-color").map(Argb::parse),
                Json.bool(o, "bold", false),
                Json.bool(o, "italic", false),
                Json.enumValue(o, "align", TextStyle.Align.class, TextStyle.Align.CENTER),
                Json.optInt(o, "max-width"));
    }

    private static ButtonState buttonState(JsonObject o) {
        return new ButtonState(Json.optStr(o, "image"), Json.optStr(o, "tint").map(Rgb::parse),
                Json.optStr(o, "label-color").map(Rgb::parse), Json.optObj(o, "sound").map(ModelParser::sound),
                Json.integer(o, "ticks", 4));
    }

    private static Animation animation(JsonObject o) {
        return new Animation(o.get("ticks-per-frame").getAsInt(), Json.bool(o, "loop", true),
                Json.integer(o, "start-frame", 0));
    }

    private static SoundRef sound(JsonObject o) {
        return new SoundRef(o.get("sound").getAsString(), (float) Json.dbl(o, "volume", 1.0),
                (float) Json.dbl(o, "pitch", 1.0), Json.str(o, "category", "ui"));
    }

    private static Element.SlotItem slotItem(JsonObject o) {
        List<String> lore = new ArrayList<>();
        for (JsonElement e : Json.list(o, "lore")) {
            lore.add(e.getAsString());
        }
        return new Element.SlotItem(o.get("material").getAsString(), Json.optStr(o, "name"), lore,
                Json.optStr(o, "item-model"), Json.integer(o, "amount", 1));
    }

    private static Actions actions(Optional<JsonObject> o) {
        if (o.isEmpty()) {
            return Actions.EMPTY;
        }
        return new Actions(actionList(o.get(), "click"), actionList(o.get(), "right-click"), actionList(o.get(), "hover"));
    }

    private static List<Action> actionList(JsonObject o, String key) {
        List<Action> out = new ArrayList<>();
        for (JsonElement e : Json.list(o, key)) {
            out.add(action(e.getAsJsonObject()));
        }
        return out;
    }

    public static Action action(JsonObject o) {
        String type = o.get("type").getAsString().toLowerCase(Locale.ROOT);
        return switch (type) {
            case "command" -> new Action.Command(o.get("command").getAsString());
            case "run-as-console" -> new Action.RunAsConsole(o.get("command").getAsString());
            case "open-screen" -> new Action.OpenScreen(o.get("screen").getAsString());
            case "close" -> new Action.Close();
            case "sound" -> new Action.Sound(new SoundRef(o.get("sound").getAsString(),
                    (float) Json.dbl(o, "volume", 1.0), (float) Json.dbl(o, "pitch", 1.0), "ui"));
            case "message" -> new Action.Message(o.get("text").getAsString());
            default -> throw new ModelException("/type", "unknown action type " + type);
        };
    }

    private static void checkUniqueIds(List<Element> elements, String path) {
        Set<String> seen = new HashSet<>();
        int i = 0;
        for (Element e : elements) {
            if (!seen.add(e.id())) {
                throw new ModelException(path + "/" + i + "/id", "duplicate element id '" + e.id() + "'");
            }
            i++;
        }
    }

    /** Depth-first list of every element including group children. */
    public static List<Element> flatten(List<Element> elements) {
        List<Element> out = new ArrayList<>();
        for (Element e : elements) {
            out.add(e);
            if (e instanceof Element.Group g) {
                out.addAll(flatten(g.children()));
            }
        }
        return out;
    }

    /** Every image key referenced by the elements (images, buttons and their states). */
    public static Set<String> referencedImages(List<Element> elements) {
        Set<String> out = new HashSet<>();
        for (Element e : flatten(elements)) {
            if (e instanceof Element.Image img) {
                out.add(img.image());
            } else if (e instanceof Element.Button b) {
                b.image().ifPresent(out::add);
                for (ButtonState s : b.states().values()) {
                    s.image().ifPresent(out::add);
                }
            }
        }
        return out;
    }
}
