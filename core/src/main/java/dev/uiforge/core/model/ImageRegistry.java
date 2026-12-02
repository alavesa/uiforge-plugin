package dev.uiforge.core.model;

import java.util.Collections;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/** All images of a project, keyed by identifier. Sorted so that iteration order is deterministic. */
public record ImageRegistry(Map<String, ImageEntry> images) {
    public static final ImageRegistry EMPTY = new ImageRegistry(Map.of());

    public ImageRegistry {
        images = Collections.unmodifiableMap(new TreeMap<>(images));
    }

    public Optional<ImageEntry> get(String key) {
        return Optional.ofNullable(images.get(key));
    }

    public boolean contains(String key) {
        return images.containsKey(key);
    }
}
