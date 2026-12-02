package dev.uiforge.core.glyph;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The character grid of the vanilla {@code minecraft:font/ascii.png} (16x16 cells), extracted from the 26.3 client
 * and shipped as a resource. Positioned text fonts reuse the vanilla texture with this grid.
 */
public final class AsciiGrid {

    public static final String RESOURCE = "/uiforge/font/ascii_chars.json";
    public static final String TEXTURE = "minecraft:font/ascii.png";
    public static final char REPLACEMENT = '?';

    private static final class Holder {
        static final AsciiGrid INSTANCE = load();
    }

    private final List<String> rows;
    private final Set<Integer> codePoints;

    private AsciiGrid(List<String> rows) {
        this.rows = List.copyOf(rows);
        Set<Integer> cps = new HashSet<>();
        for (String row : rows) {
            row.codePoints().filter(cp -> cp != 0).forEach(cps::add);
        }
        this.codePoints = Set.copyOf(cps);
    }

    public static AsciiGrid get() {
        return Holder.INSTANCE;
    }

    private static AsciiGrid load() {
        try (InputStream in = AsciiGrid.class.getResourceAsStream(RESOURCE)) {
            if (in == null) {
                throw new IllegalStateException("missing resource " + RESOURCE);
            }
            JsonObject o = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
            JsonArray chars = o.getAsJsonArray("chars");
            List<String> rows = new ArrayList<>();
            for (JsonElement e : chars) {
                rows.add(e.getAsString());
            }
            return new AsciiGrid(rows);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** The 16 rows of 16 characters, for the provider's {@code chars} array. */
    public List<String> rows() {
        return rows;
    }

    public boolean contains(int codePoint) {
        return codePoints.contains(codePoint);
    }

    /** Replaces characters the font cannot draw with {@link #REPLACEMENT}; returns the input when nothing changed. */
    public String sanitize(String text) {
        StringBuilder sb = null;
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            int len = Character.charCount(cp);
            if (!codePoints.contains(cp)) {
                if (sb == null) {
                    sb = new StringBuilder(text.substring(0, i));
                }
                sb.append(REPLACEMENT);
            } else if (sb != null) {
                sb.appendCodePoint(cp);
            }
            i += len;
        }
        return sb == null ? text : sb.toString();
    }
}
