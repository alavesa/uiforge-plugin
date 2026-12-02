package dev.uiforge.plugin.project;

import com.google.gson.JsonObject;
import dev.uiforge.core.Diagnostic;
import dev.uiforge.core.glyph.ImageInfo;
import dev.uiforge.core.model.Hud;
import dev.uiforge.core.model.ImageRegistry;
import dev.uiforge.core.model.LangTable;
import dev.uiforge.core.model.Screen;
import dev.uiforge.plugin.config.PluginConfig;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/** Immutable snapshot of everything loaded from the data folder. Replaced wholesale on reload. */
public record Project(PluginConfig config, ImageRegistry images, Map<String, ImageInfo> imageInfos,
                      Map<String, Screen> screens, Map<String, Hud> huds, Map<String, LangTable> lang,
                      JsonObject cursorDoc, List<Diagnostic> problems) {

    public Project {
        imageInfos = java.util.Collections.unmodifiableMap(new TreeMap<>(imageInfos));
        screens = java.util.Collections.unmodifiableMap(new TreeMap<>(screens));
        huds = java.util.Collections.unmodifiableMap(new TreeMap<>(huds));
        lang = java.util.Collections.unmodifiableMap(new TreeMap<>(lang));
        problems = List.copyOf(problems);
    }

    public Optional<Screen> screen(String id) {
        return Optional.ofNullable(screens.get(id));
    }

    public Optional<Hud> hud(String id) {
        return Optional.ofNullable(huds.get(id));
    }

    public Optional<ImageInfo> image(String key) {
        return Optional.ofNullable(imageInfos.get(key));
    }

    /** Lang table for a locale ("fi_fi" falls back to "fi", then to the configured default, then empty). */
    public LangTable lang(String locale) {
        String l = locale == null ? "" : locale.toLowerCase(java.util.Locale.ROOT);
        LangTable t = lang.get(l);
        if (t == null && l.contains("_")) {
            t = lang.get(l.substring(0, l.indexOf('_')));
        }
        if (t == null) {
            t = lang.get(config.locale());
        }
        return t == null ? LangTable.EMPTY : t;
    }

    public boolean hasErrors() {
        return problems.stream().anyMatch(Diagnostic::isError);
    }
}
