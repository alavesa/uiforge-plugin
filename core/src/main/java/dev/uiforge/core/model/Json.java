package dev.uiforge.core.model;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;

/** Small typed accessors over Gson objects, with defaults. Used after schema validation, so types are trusted. */
final class Json {
    private Json() {
    }

    static String str(JsonObject o, String key, String def) {
        return o.has(key) && !o.get(key).isJsonNull() ? o.get(key).getAsString() : def;
    }

    static Optional<String> optStr(JsonObject o, String key) {
        return o.has(key) && !o.get(key).isJsonNull() ? Optional.of(o.get(key).getAsString()) : Optional.empty();
    }

    static int integer(JsonObject o, String key, int def) {
        return o.has(key) && !o.get(key).isJsonNull() ? o.get(key).getAsInt() : def;
    }

    static OptionalInt optInt(JsonObject o, String key) {
        return o.has(key) && !o.get(key).isJsonNull() ? OptionalInt.of(o.get(key).getAsInt()) : OptionalInt.empty();
    }

    static double dbl(JsonObject o, String key, double def) {
        return o.has(key) && !o.get(key).isJsonNull() ? o.get(key).getAsDouble() : def;
    }

    static boolean bool(JsonObject o, String key, boolean def) {
        return o.has(key) && !o.get(key).isJsonNull() ? o.get(key).getAsBoolean() : def;
    }

    static Optional<JsonObject> optObj(JsonObject o, String key) {
        return o.has(key) && o.get(key).isJsonObject() ? Optional.of(o.getAsJsonObject(key)) : Optional.empty();
    }

    static List<JsonElement> list(JsonObject o, String key) {
        List<JsonElement> out = new ArrayList<>();
        if (o.has(key) && o.get(key).isJsonArray()) {
            JsonArray array = o.getAsJsonArray(key);
            for (JsonElement e : array) {
                out.add(e);
            }
        }
        return out;
    }

    static <E extends Enum<E>> E enumValue(JsonObject o, String key, Class<E> type, E def) {
        if (!o.has(key) || o.get(key).isJsonNull()) {
            return def;
        }
        return Enum.valueOf(type, o.get(key).getAsString().toUpperCase(java.util.Locale.ROOT).replace('-', '_'));
    }
}
