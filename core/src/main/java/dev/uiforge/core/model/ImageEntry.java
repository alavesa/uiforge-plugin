package dev.uiforge.core.model;

/** One entry of {@code images.yml}. */
public record ImageEntry(String key, String file, Frames frames, String description) {
}
