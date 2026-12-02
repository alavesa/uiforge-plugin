package dev.uiforge.plugin.project;

import com.google.gson.JsonObject;
import dev.uiforge.core.Diagnostic;
import dev.uiforge.core.io.BackupRotation;
import dev.uiforge.core.io.YamlIo;
import dev.uiforge.core.schema.ProjectLayout;
import dev.uiforge.core.schema.UiForgeSchema;
import dev.uiforge.core.schema.ValidationError;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Owns the current {@link Project} and the files behind it. Writes are atomic with backup rotation and are followed
 * by a reload, so the in-memory project always matches the disk. Listeners learn about every swap.
 */
public final class ProjectStore {

    private final Path dataDir;
    private final Logger log;
    private final ProjectLoader loader;
    private final List<Consumer<Project>> listeners = new CopyOnWriteArrayList<>();
    private volatile Project project;

    public ProjectStore(Path dataDir, Logger log) {
        this.dataDir = dataDir;
        this.log = log;
        this.loader = new ProjectLoader(dataDir);
    }

    public Path dataDir() {
        return dataDir;
    }

    public Project project() {
        return project;
    }

    public void onReload(Consumer<Project> listener) {
        listeners.add(listener);
    }

    /** Loads (or reloads) everything and logs every problem. Returns the new project. */
    public synchronized Project reload() {
        Project loaded = loader.load();
        for (Diagnostic d : loaded.problems()) {
            log.log(d.isError() ? Level.WARNING : Level.INFO, d.display());
        }
        log.info("project loaded: " + loaded.screens().size() + " screens, " + loaded.huds().size() + " huds, "
                + loaded.imageInfos().size() + " images, " + loaded.lang().size() + " locales"
                + (loaded.hasErrors() ? " (" + loaded.problems().stream().filter(Diagnostic::isError).count() + " errors)" : ""));
        project = loaded;
        for (Consumer<Project> l : listeners) {
            try {
                l.accept(loaded);
            } catch (RuntimeException e) {
                log.log(Level.WARNING, "reload listener failed", e);
            }
        }
        return loaded;
    }

    /**
     * Validates and writes a screen or HUD document (atomic, with backups), then reloads. Returns validation errors
     * instead of writing when the document is invalid.
     */
    public synchronized List<ValidationError> save(ProjectLayout kind, String id, JsonObject document, int backups) throws IOException {
        List<ValidationError> errors = UiForgeSchema.validator().validate(document, kind.ref());
        if (!errors.isEmpty()) {
            return errors;
        }
        if (!document.has("id") || !document.get("id").getAsString().equals(id)) {
            return List.of(new ValidationError("/id", kind.ref(), "id must be '" + id + "'"));
        }
        Path file = fileFor(kind, id);
        BackupRotation.rotate(file, backups);
        YamlIo.write(file, document, "Written by the " + dev.uiforge.core.Brand.NAME + " editor");
        reload();
        return List.of();
    }

    /**
     * Validates and writes without reloading (for callers on web threads, which then schedule {@link #reload()} on the
     * main thread). Returns validation errors instead of writing when the document is invalid.
     */
    public synchronized List<ValidationError> write(ProjectLayout kind, String id, JsonObject document, int backups) throws IOException {
        List<ValidationError> errors = UiForgeSchema.validator().validate(document, kind.ref());
        if (!errors.isEmpty()) {
            return errors;
        }
        if (!document.has("id") || !document.get("id").getAsString().equals(id)) {
            return List.of(new ValidationError("/id", kind.ref(), "id must be '" + id + "'"));
        }
        Path file = fileFor(kind, id);
        BackupRotation.rotate(file, backups);
        YamlIo.write(file, document, "Written by the " + dev.uiforge.core.Brand.NAME + " editor");
        return List.of();
    }

    /** Deletes without reloading. */
    public synchronized boolean deleteFile(ProjectLayout kind, String id, int backups) throws IOException {
        Path file = fileFor(kind, id);
        if (!Files.exists(file)) {
            return false;
        }
        BackupRotation.rotate(file, backups);
        Files.delete(file);
        return true;
    }

    /** Writes a PNG and its registry entry without reloading. */
    public synchronized void writeImage(String key, byte[] png, dev.uiforge.core.model.Frames frames, int backups) throws IOException {
        if (!key.matches("^[a-z][a-z0-9_]{0,63}$")) {
            throw new IOException("bad image key " + key);
        }
        dev.uiforge.core.pack.PngInspector.inspect(png);
        Path file = dataDir.resolve("images").resolve(key + ".png");
        dev.uiforge.core.io.AtomicFiles.write(file, png);
        Path imagesYml = dataDir.resolve("images.yml");
        List<Diagnostic> problems = new ArrayList<>();
        JsonObject doc = loader.read("images.yml", ProjectLayout.IMAGES, problems).orElseGet(() -> {
            JsonObject o = new JsonObject();
            o.addProperty("schema", 1);
            o.add("images", new JsonObject());
            return o;
        });
        JsonObject entry = new JsonObject();
        entry.addProperty("file", "images/" + key + ".png");
        if (frames.count() > 1) {
            JsonObject f = new JsonObject();
            f.addProperty("count", frames.count());
            f.addProperty("direction", frames.direction().name().toLowerCase(java.util.Locale.ROOT));
            entry.add("frames", f);
        }
        doc.getAsJsonObject("images").add(key, entry);
        BackupRotation.rotate(imagesYml, backups);
        YamlIo.write(imagesYml, doc, "Image registry. Written by the " + dev.uiforge.core.Brand.NAME + " editor");
    }

    /** Removes an image file and its registry entry without reloading. */
    public synchronized boolean deleteImage(String key, int backups) throws IOException {
        if (!key.matches("^[a-z][a-z0-9_]{0,63}$")) {
            return false;
        }
        Path imagesYml = dataDir.resolve("images.yml");
        List<Diagnostic> problems = new ArrayList<>();
        java.util.Optional<JsonObject> docOpt = loader.read("images.yml", ProjectLayout.IMAGES, problems);
        if (docOpt.isEmpty() || !docOpt.get().getAsJsonObject("images").has(key)) {
            return false;
        }
        JsonObject doc = docOpt.get();
        String file = doc.getAsJsonObject("images").getAsJsonObject(key).get("file").getAsString();
        doc.getAsJsonObject("images").remove(key);
        BackupRotation.rotate(imagesYml, backups);
        YamlIo.write(imagesYml, doc, "Image registry. Written by the " + dev.uiforge.core.Brand.NAME + " editor");
        Path png = dataDir.resolve(file).normalize();
        if (png.startsWith(dataDir.resolve("images").normalize())) {
            Files.deleteIfExists(png);
        }
        return true;
    }

    /** Raw validated documents of every screen or HUD (for the web editor's project snapshot). */
    public java.util.Map<String, JsonObject> documents(ProjectLayout kind) {
        java.util.Map<String, JsonObject> out = new java.util.TreeMap<>();
        java.util.Set<String> ids = kind == ProjectLayout.SCREEN ? project.screens().keySet() : project.huds().keySet();
        for (String id : ids) {
            document(kind, id).ifPresent(d -> out.put(id, d));
        }
        return out;
    }

    public synchronized boolean delete(ProjectLayout kind, String id, int backups) throws IOException {
        Path file = fileFor(kind, id);
        if (!Files.exists(file)) {
            return false;
        }
        BackupRotation.rotate(file, backups);
        Files.delete(file);
        reload();
        return true;
    }

    /** Writes a PNG into images/ and registers it in images.yml (atomic), then reloads. */
    public synchronized void saveImage(String key, byte[] png, dev.uiforge.core.model.Frames frames, int backups) throws IOException {
        if (!key.matches("^[a-z][a-z0-9_]{0,63}$")) {
            throw new IOException("bad image key " + key);
        }
        dev.uiforge.core.pack.PngInspector.inspect(png);
        Path file = dataDir.resolve("images").resolve(key + ".png");
        dev.uiforge.core.io.AtomicFiles.write(file, png);
        Path imagesYml = dataDir.resolve("images.yml");
        List<Diagnostic> problems = new ArrayList<>();
        JsonObject doc = loader.read("images.yml", ProjectLayout.IMAGES, problems).orElseGet(() -> {
            JsonObject o = new JsonObject();
            o.addProperty("schema", 1);
            o.add("images", new JsonObject());
            return o;
        });
        JsonObject entry = new JsonObject();
        entry.addProperty("file", "images/" + key + ".png");
        if (frames.count() > 1) {
            JsonObject f = new JsonObject();
            f.addProperty("count", frames.count());
            f.addProperty("direction", frames.direction().name().toLowerCase(java.util.Locale.ROOT));
            entry.add("frames", f);
        }
        doc.getAsJsonObject("images").add(key, entry);
        BackupRotation.rotate(imagesYml, backups);
        YamlIo.write(imagesYml, doc, "Image registry. Written by the " + dev.uiforge.core.Brand.NAME + " editor");
        reload();
    }

    public Path fileFor(ProjectLayout kind, String id) {
        if (!id.matches("^[a-z][a-z0-9_]{0,63}$")) {
            throw new IllegalArgumentException("bad id " + id);
        }
        return switch (kind) {
            case SCREEN -> dataDir.resolve("screens").resolve(id + ".yml");
            case HUD -> dataDir.resolve("huds").resolve(id + ".yml");
            default -> throw new IllegalArgumentException("not an editable document kind: " + kind);
        };
    }

    /** Raw validated document of a screen or HUD (for the editors), empty when missing or invalid. */
    public java.util.Optional<JsonObject> document(ProjectLayout kind, String id) {
        List<Diagnostic> problems = new ArrayList<>();
        String rel = (kind == ProjectLayout.SCREEN ? "screens/" : "huds/") + id + ".yml";
        return loader.read(rel, kind, problems);
    }
}
