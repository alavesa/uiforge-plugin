package dev.uiforge.plugin.player;

import com.google.gson.JsonElement;
import dev.uiforge.core.io.YamlIo;
import dev.uiforge.core.schema.ProjectLayout;
import dev.uiforge.core.schema.UiForgeSchema;
import dev.uiforge.core.schema.ValidationError;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Per-player files under {@code players/}. Reads are cached; writes are atomic and may run synchronously (the cursor
 * engine must know the snapshot is on disk before it changes the player) or asynchronously.
 */
public final class PlayerDataStore {

    private final Path dir;
    private final Logger log;
    private final Map<UUID, PlayerData> cache = new ConcurrentHashMap<>();

    public PlayerDataStore(Path dataDir, Logger log) {
        this.dir = dataDir.resolve("players");
        this.log = log;
    }

    public PlayerData get(UUID id) {
        return cache.computeIfAbsent(id, this::load);
    }

    private PlayerData load(UUID id) {
        Path file = dir.resolve(id + ".yml");
        if (!Files.isRegularFile(file)) {
            return PlayerData.EMPTY;
        }
        try {
            JsonElement raw = YamlIo.read(file);
            if (!raw.isJsonObject()) {
                return PlayerData.EMPTY;
            }
            List<ValidationError> errors = UiForgeSchema.validator().validate(raw, ProjectLayout.PLAYER.ref());
            if (!errors.isEmpty()) {
                log.warning("players/" + id + ".yml is invalid and is ignored: " + errors.get(0).display());
                return PlayerData.EMPTY;
            }
            return PlayerData.fromJson(raw.getAsJsonObject());
        } catch (IOException | RuntimeException e) {
            log.log(Level.WARNING, "could not read players/" + id + ".yml", e);
            return PlayerData.EMPTY;
        }
    }

    /** Writes synchronously (fsync + atomic move). Throws when the write fails: callers must not proceed. */
    public void saveNow(UUID id, PlayerData data) throws IOException {
        cache.put(id, data);
        YamlIo.write(dir.resolve(id + ".yml"), data.toJson(), "Per-player data. Written by " + dev.uiforge.core.Brand.NAME);
    }

    /** Updates the cache now and writes on the given async executor. */
    public void save(UUID id, PlayerData data, Consumer<Runnable> async) {
        cache.put(id, data);
        async.accept(() -> {
            try {
                YamlIo.write(dir.resolve(id + ".yml"), data.toJson(), "Per-player data. Written by " + dev.uiforge.core.Brand.NAME);
            } catch (IOException e) {
                log.log(Level.WARNING, "could not write players/" + id + ".yml", e);
            }
        });
    }

    public void evict(UUID id) {
        cache.remove(id);
    }
}
