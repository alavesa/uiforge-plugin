package dev.uiforge.web;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonSyntaxException;
import java.util.Optional;

/** Gson helpers for the API. */
public final class JsonUtil {

    public static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();

    private JsonUtil() {
    }

    public static Optional<JsonObject> parseObject(String text) {
        try {
            JsonElement e = JsonParser.parseString(text);
            return e.isJsonObject() ? Optional.of(e.getAsJsonObject()) : Optional.empty();
        } catch (JsonSyntaxException | IllegalStateException e) {
            return Optional.empty();
        }
    }

    public static JsonObject error(String code, String message) {
        JsonObject o = new JsonObject();
        o.addProperty("error", code);
        o.addProperty("message", message);
        return o;
    }

    public static HttpResponse json(int status, JsonElement body) {
        return HttpResponse.json(status, GSON.toJson(body));
    }

    public static HttpResponse fail(int status, String code, String message) {
        return json(status, error(code, message));
    }
}
