package dev.uiforge.core.io;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * Keeps {@code n} numbered copies of a file in a {@code .backups} directory next to it:
 * {@code .backups/<name>.1.yml} is the newest. Called before an editor overwrites a file.
 */
public final class BackupRotation {

    private BackupRotation() {
    }

    /** Rotates existing backups up by one and copies {@code file} to slot 1. No-op when {@code keep} is 0 or the file is missing. */
    public static void rotate(Path file, int keep) throws IOException {
        if (keep <= 0 || !Files.isRegularFile(file)) {
            return;
        }
        Path dir = file.resolveSibling(".backups");
        Files.createDirectories(dir);
        String name = file.getFileName().toString();
        int dot = name.lastIndexOf('.');
        String base = dot < 0 ? name : name.substring(0, dot);
        String ext = dot < 0 ? "" : name.substring(dot);
        Path oldest = dir.resolve(base + "." + keep + ext);
        Files.deleteIfExists(oldest);
        for (int i = keep - 1; i >= 1; i--) {
            Path from = dir.resolve(base + "." + i + ext);
            if (Files.exists(from)) {
                Files.move(from, dir.resolve(base + "." + (i + 1) + ext), StandardCopyOption.REPLACE_EXISTING);
            }
        }
        Files.copy(file, dir.resolve(base + ".1" + ext), StandardCopyOption.REPLACE_EXISTING);
    }
}
