package dev.uiforge.plugin.web;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.logging.Logger;

/** Appends one line per security-relevant web event to {@code logs/web-audit.log}. Thread-safe. */
public final class WebAuditLog {

    private final Path file;
    private final Logger log;
    private final boolean enabled;

    public WebAuditLog(Path dataDir, Logger log, boolean enabled) {
        this.file = dataDir.resolve("logs").resolve("web-audit.log");
        this.log = log;
        this.enabled = enabled;
    }

    public synchronized void record(String event, String actor, String detail) {
        if (!enabled) {
            return;
        }
        String line = Instant.now() + " " + event + " actor=" + actor + " " + detail.replace('\n', ' ') + "\n";
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, line, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            log.warning("audit log write failed: " + e.getMessage());
        }
    }
}
