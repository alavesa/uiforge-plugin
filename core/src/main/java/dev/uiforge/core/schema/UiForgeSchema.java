package dev.uiforge.core.schema;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;

/** Loads the packaged {@code uiforge/schema/uiforge.schema.json} and exposes the one validator instance. */
public final class UiForgeSchema {

    public static final String RESOURCE = "/uiforge/schema/uiforge.schema.json";

    private static final class Holder {
        static final JsonObject SCHEMA = load();
        static final JsonSchemaValidator VALIDATOR = new JsonSchemaValidator(SCHEMA);
    }

    private UiForgeSchema() {
    }

    public static JsonObject schema() {
        return Holder.SCHEMA;
    }

    public static JsonSchemaValidator validator() {
        return Holder.VALIDATOR;
    }

    /** Schema version declared by the document ({@code x-uiforge-schema-version}). */
    public static int version() {
        return Holder.SCHEMA.get("x-uiforge-schema-version").getAsInt();
    }

    private static JsonObject load() {
        try (InputStream in = UiForgeSchema.class.getResourceAsStream(RESOURCE)) {
            if (in == null) {
                throw new IllegalStateException("schema resource missing: " + RESOURCE);
            }
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
