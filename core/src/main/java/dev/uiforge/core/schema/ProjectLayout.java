package dev.uiforge.core.schema;

import java.util.Optional;

/** Maps a project-relative file path to the kind of document it must contain. Mirrors the web editor's mapping. */
public enum ProjectLayout {
    CONFIG("#/$defs/configFile"),
    IMAGES("#/$defs/imagesFile"),
    CURSOR("#/$defs/cursorFile"),
    GLYPHS_LOCK("#/$defs/glyphsLockFile"),
    SCREEN("#/$defs/screenFile"),
    HUD("#/$defs/hudFile"),
    LANG("#/$defs/langFile"),
    PLAYER("#/$defs/playerFile");

    private final String ref;

    ProjectLayout(String ref) {
        this.ref = ref;
    }

    /** JSON pointer of the schema definition for this kind. */
    public String ref() {
        return ref;
    }

    /** Resolves a path relative to the project root (forward slashes) to its kind, if it is a UIForge file. */
    public static Optional<ProjectLayout> of(String relativePath) {
        String p = relativePath.replace('\\', '/');
        if (!p.endsWith(".yml")) {
            return Optional.empty();
        }
        return switch (p) {
            case "config.yml" -> Optional.of(CONFIG);
            case "images.yml" -> Optional.of(IMAGES);
            case "cursor.yml" -> Optional.of(CURSOR);
            case "glyphs.lock.yml" -> Optional.of(GLYPHS_LOCK);
            default -> {
                if (p.startsWith("screens/") && !p.contains("/.")) {
                    yield Optional.of(SCREEN);
                }
                if (p.startsWith("huds/") && !p.contains("/.")) {
                    yield Optional.of(HUD);
                }
                if (p.startsWith("lang/")) {
                    yield Optional.of(LANG);
                }
                if (p.startsWith("players/")) {
                    yield Optional.of(PLAYER);
                }
                yield Optional.empty();
            }
        };
    }
}
