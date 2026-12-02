package dev.uiforge.core.model;

import java.util.Collections;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/** Strings of one locale ({@code lang/<locale>.yml}). */
public record LangTable(Map<String, String> strings) {
    public static final LangTable EMPTY = new LangTable(Map.of());

    public LangTable {
        strings = Collections.unmodifiableMap(new TreeMap<>(strings));
    }

    public Optional<String> get(String key) {
        return Optional.ofNullable(strings.get(key));
    }
}
