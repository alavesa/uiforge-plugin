package dev.uiforge.plugin.project;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * The example project shipped inside the jar (copied from examples/project at build time). Installed into the data
 * folder on first start so a fresh server has a working menu and HUD to look at.
 */
public final class Defaults {

    public static final List<String> FILES = List.of(
            "config.yml", "images.yml", "cursor.yml", "lang/en.yml", "screens/main_menu.yml", "screens/shop.yml", "huds/status.yml",
            "images/panel_bg.png", "images/logo.png", "images/btn_normal.png", "images/btn_hover.png",
            "images/btn_pressed.png", "images/cursor.png", "images/spinner.png", "images/dot.png");

    private Defaults() {
    }

    /** Copies every default file that does not exist yet. Returns the number of files written. */
    public static int install(Path dataDir, ClassLoader loader) throws IOException {
        int written = 0;
        for (String file : FILES) {
            Path target = dataDir.resolve(file);
            if (Files.exists(target)) {
                continue;
            }
            try (InputStream in = loader.getResourceAsStream("defaults/" + file)) {
                if (in == null) {
                    throw new IOException("default resource missing from jar: defaults/" + file);
                }
                Files.createDirectories(target.getParent());
                dev.uiforge.core.io.AtomicFiles.write(target, in.readAllBytes());
                written++;
            }
        }
        Files.createDirectories(dataDir.resolve("players"));
        Files.createDirectories(dataDir.resolve("logs"));
        return written;
    }
}
