package dev.uiforge.core.model;

/** A sound to play: namespaced id plus volume, pitch and category (defaults 1, 1, ui). */
public record SoundRef(String sound, float volume, float pitch, String category) {
    public static SoundRef of(String sound) {
        return new SoundRef(sound, 1f, 1f, "ui");
    }
}
