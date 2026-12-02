package dev.uiforge.plugin.project;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.uiforge.core.Brand;
import dev.uiforge.core.Diagnostic;
import dev.uiforge.core.glyph.ImageInfo;
import dev.uiforge.core.io.YamlIo;
import dev.uiforge.core.io.YamlToJson;
import dev.uiforge.core.model.Hud;
import dev.uiforge.core.model.ImageEntry;
import dev.uiforge.core.model.ImageRegistry;
import dev.uiforge.core.model.LangTable;
import dev.uiforge.core.model.ModelException;
import dev.uiforge.core.model.ModelParser;
import dev.uiforge.core.model.Screen;
import dev.uiforge.core.model.SemanticChecker;
import dev.uiforge.core.pack.ImageCodec;
import dev.uiforge.core.pack.PngInspector;
import dev.uiforge.core.schema.JsonSchemaValidator;
import dev.uiforge.core.schema.Migrations;
import dev.uiforge.core.schema.ProjectLayout;
import dev.uiforge.core.schema.UiForgeSchema;
import dev.uiforge.core.schema.ValidationError;
import dev.uiforge.plugin.config.PluginConfig;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Reads the data folder into a {@link Project}. Every file is validated against the schema and migrated; a broken
 * file is reported and skipped (the rest of the project still loads) except {@code config.yml}, which falls back to
 * defaults with an error so the server stays usable.
 */
public final class ProjectLoader {

    public static final String FILL_IMAGE = dev.uiforge.plugin.screen.ScreenSession.FILL_IMAGE;

    private final Path dataDir;
    private final Migrations migrations = new Migrations(Brand.SCHEMA_VERSION);
    private final JsonSchemaValidator validator = UiForgeSchema.validator();

    public ProjectLoader(Path dataDir) {
        this.dataDir = dataDir;
    }

    public Project load() {
        List<Diagnostic> problems = new ArrayList<>();

        PluginConfig config = read("config.yml", ProjectLayout.CONFIG, problems).map(PluginConfig::from)
                .orElseGet(PluginConfig::defaults);

        ImageRegistry registry = read("images.yml", ProjectLayout.IMAGES, problems).map(ModelParser::images)
                .orElse(ImageRegistry.EMPTY);
        Map<String, ImageInfo> infos = new HashMap<>();
        for (ImageEntry entry : registry.images().values()) {
            Path file = dataDir.resolve(entry.file()).normalize();
            if (!file.startsWith(dataDir.resolve("images").normalize())) {
                problems.add(Diagnostic.error("images.yml#" + entry.key(), "file must stay inside images/: " + entry.file()));
                continue;
            }
            try {
                ImageInfo info = ImageCodec.decode(entry.key(), Files.readAllBytes(file), entry.frames());
                if (!info.framesDivideEvenly()) {
                    problems.add(Diagnostic.error("images.yml#" + entry.key(), "PNG " + info.width() + "x" + info.height()
                            + " does not divide into " + entry.frames().count() + " frames"));
                    continue;
                }
                infos.put(entry.key(), info);
            } catch (IOException e) {
                problems.add(Diagnostic.error("images.yml#" + entry.key(), "cannot read " + entry.file() + ": " + e.getMessage()));
            } catch (PngInspector.InvalidPngException e) {
                problems.add(Diagnostic.error("images.yml#" + entry.key(), entry.file() + ": " + e.getMessage()));
            }
        }
        // Built-in 1x1 white image for colour fills (screen backgrounds). Projects may not define this key.
        if (infos.containsKey(FILL_IMAGE)) {
            problems.add(Diagnostic.error("images.yml#" + FILL_IMAGE, "'" + FILL_IMAGE + "' is reserved for the built-in fill image"));
            infos.remove(FILL_IMAGE);
        }
        infos.put(FILL_IMAGE, new ImageInfo(FILL_IMAGE, 1, 1, dev.uiforge.core.model.Frames.SINGLE, new int[] {0xFFFFFFFF}));
        ImageRegistry loadedImages = new ImageRegistry(registry.images().entrySet().stream()
                .filter(e -> infos.containsKey(e.getKey()))
                .collect(java.util.stream.Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue)));

        Map<String, Screen> screens = new HashMap<>();
        for (Path file : list("screens")) {
            String rel = "screens/" + file.getFileName();
            read(rel, ProjectLayout.SCREEN, problems).ifPresent(doc -> {
                try {
                    Screen screen = ModelParser.screen(doc);
                    String expected = stripYml(file.getFileName().toString());
                    if (!screen.id().equals(expected)) {
                        problems.add(Diagnostic.error(rel, "screen id '" + screen.id() + "' must equal the file name '" + expected + "'"));
                        return;
                    }
                    screens.put(screen.id(), screen);
                } catch (ModelException e) {
                    problems.add(Diagnostic.error(rel + "#" + e.path(), e.getMessage()));
                }
            });
        }
        Map<String, Hud> huds = new HashMap<>();
        for (Path file : list("huds")) {
            String rel = "huds/" + file.getFileName();
            read(rel, ProjectLayout.HUD, problems).ifPresent(doc -> {
                try {
                    Hud hud = ModelParser.hud(doc);
                    String expected = stripYml(file.getFileName().toString());
                    if (!hud.id().equals(expected)) {
                        problems.add(Diagnostic.error(rel, "hud id '" + hud.id() + "' must equal the file name '" + expected + "'"));
                        return;
                    }
                    huds.put(hud.id(), hud);
                } catch (ModelException e) {
                    problems.add(Diagnostic.error(rel + "#" + e.path(), e.getMessage()));
                }
            });
        }
        Set<String> screenIds = new HashSet<>(screens.keySet());
        for (Screen s : screens.values()) {
            for (SemanticChecker.Problem p : SemanticChecker.checkScreen(s, "screens/" + s.id() + ".yml", loadedImages, screenIds)) {
                problems.add(toDiagnostic(p));
            }
        }
        for (Hud h : huds.values()) {
            for (SemanticChecker.Problem p : SemanticChecker.checkHud(h, "huds/" + h.id() + ".yml", loadedImages, screenIds)) {
                problems.add(toDiagnostic(p));
            }
        }

        Map<String, LangTable> lang = new HashMap<>();
        for (Path file : list("lang")) {
            String rel = "lang/" + file.getFileName();
            read(rel, ProjectLayout.LANG, problems).ifPresent(doc ->
                    lang.put(stripYml(file.getFileName().toString()).toLowerCase(java.util.Locale.ROOT), ModelParser.lang(doc)));
        }

        JsonObject cursor = read("cursor.yml", ProjectLayout.CURSOR, problems).orElseGet(() -> {
            JsonObject o = new JsonObject();
            o.addProperty("schema", 1);
            o.addProperty("mode", "AUTO");
            o.addProperty("renderer", "AUTO");
            return o;
        });

        return new Project(config, loadedImages, infos, screens, huds, lang, cursor, problems);
    }

    /** Validates and migrates one file; empty when missing or invalid (problems explain why). */
    public Optional<JsonObject> read(String relative, ProjectLayout kind, List<Diagnostic> problems) {
        Path file = dataDir.resolve(relative);
        if (!Files.isRegularFile(file)) {
            return Optional.empty();
        }
        JsonElement raw;
        try {
            raw = YamlIo.read(file);
        } catch (IOException | YamlToJson.YamlFormatException e) {
            problems.add(Diagnostic.error(relative, e.getMessage()));
            return Optional.empty();
        }
        if (!raw.isJsonObject()) {
            problems.add(Diagnostic.error(relative, "file must contain a YAML mapping"));
            return Optional.empty();
        }
        JsonObject doc;
        try {
            doc = migrations.migrate(raw.getAsJsonObject());
        } catch (Migrations.UnsupportedSchemaVersion e) {
            problems.add(Diagnostic.error(relative, e.getMessage()));
            return Optional.empty();
        }
        List<ValidationError> errors = validator.validate(doc, kind.ref());
        if (!errors.isEmpty()) {
            for (ValidationError error : errors) {
                problems.add(Diagnostic.error(relative + "#" + error.instancePath(), error.message()));
            }
            return Optional.empty();
        }
        return Optional.of(doc);
    }

    private List<Path> list(String dir) {
        Path d = dataDir.resolve(dir);
        if (!Files.isDirectory(d)) {
            return List.of();
        }
        try (Stream<Path> s = Files.list(d)) {
            return s.filter(p -> p.toString().endsWith(".yml") && !p.getFileName().toString().startsWith("."))
                    .sorted().toList();
        } catch (IOException e) {
            return List.of();
        }
    }

    private static String stripYml(String name) {
        return name.endsWith(".yml") ? name.substring(0, name.length() - 4) : name;
    }

    private static Diagnostic toDiagnostic(SemanticChecker.Problem p) {
        Diagnostic.Severity s = p.severity() == SemanticChecker.Problem.Severity.ERROR ? Diagnostic.Severity.ERROR
                : Diagnostic.Severity.WARNING;
        return new Diagnostic(s, p.source() + "#" + p.path(), p.message());
    }
}
