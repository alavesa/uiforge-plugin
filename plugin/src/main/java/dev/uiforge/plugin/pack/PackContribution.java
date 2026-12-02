package dev.uiforge.plugin.pack;

import java.util.Map;
import java.util.TreeMap;

/**
 * Files another plugin wants inside the UIForge pack (merge API). Paths are zip paths such as
 * {@code assets/myplugin/font/icons.json}. Rules: nothing under {@code assets/uiforge/}, no {@code pack.mcmeta}, no
 * duplicates across contributions. Violations are reported and the offending entry is dropped; the pack still builds.
 */
public record PackContribution(String id, Map<String, byte[]> entries) {
    public PackContribution {
        if (!id.matches("^[a-z0-9_.-]+$")) {
            throw new IllegalArgumentException("contribution id must be [a-z0-9_.-]: " + id);
        }
        Map<String, byte[]> copy = new TreeMap<>();
        entries.forEach((k, v) -> copy.put(k, v.clone()));
        entries = java.util.Collections.unmodifiableMap(copy);
    }
}
