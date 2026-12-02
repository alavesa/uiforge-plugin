package dev.uiforge.core.pack;

import dev.uiforge.core.Diagnostic;
import java.util.List;
import java.util.Map;

/** A finished pack: bytes, hash and what went into it. */
public record BuiltPack(byte[] zip, String sha1, Stats stats, List<Diagnostic> warnings, Map<String, Integer> entrySizes) {

    public record Stats(int providers, int textures, int glyphs, int spaces, int textFonts, int bytes) { }

    public BuiltPack {
        zip = zip.clone();
        warnings = List.copyOf(warnings);
        entrySizes = Map.copyOf(entrySizes);
    }
}
