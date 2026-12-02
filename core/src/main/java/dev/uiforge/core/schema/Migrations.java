package dev.uiforge.core.schema;

import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.List;
import java.util.function.UnaryOperator;

/**
 * Schema migration hook. A migration takes a document written for version {@code n} and returns one for
 * {@code n + 1}; {@link #migrate} chains them until {@link #current()} is reached. Schema 1 has no migrations;
 * the registry exists so the first breaking change is a one-line addition plus a before/after test fixture.
 */
public final class Migrations {

    /** Raised when a document's schema version is newer than this build understands or missing. */
    public static final class UnsupportedSchemaVersion extends RuntimeException {
        public UnsupportedSchemaVersion(String message) {
            super(message);
        }
    }

    private final List<UnaryOperator<JsonObject>> steps = new ArrayList<>();
    private final int current;

    /** @param current the version this build reads natively */
    public Migrations(int current) {
        this.current = current;
    }

    /** Registers the migration from version {@code steps.size() + 1} to the next; order of registration matters. */
    public Migrations register(UnaryOperator<JsonObject> step) {
        if (steps.size() + 1 >= current) {
            throw new IllegalStateException("migration would exceed current version " + current);
        }
        steps.add(step);
        return this;
    }

    public int current() {
        return current;
    }

    /** Version this document declares, or 1 for legacy documents without {@code schema}. */
    public static int versionOf(JsonObject document) {
        if (!document.has("schema")) {
            return 1;
        }
        return document.get("schema").getAsInt();
    }

    /** Migrates a copy of {@code document} to {@link #current()}; the input is not modified. */
    public JsonObject migrate(JsonObject document) {
        int version = versionOf(document);
        if (version > current) {
            throw new UnsupportedSchemaVersion("document declares schema " + version
                    + " but this build understands up to " + current + "; update the plugin");
        }
        if (version < 1) {
            throw new UnsupportedSchemaVersion("schema version must be >= 1, was " + version);
        }
        JsonObject working = document.deepCopy();
        while (version < current) {
            working = steps.get(version - 1).apply(working);
            version++;
            working.addProperty("schema", version);
        }
        if (!working.has("schema")) {
            working.addProperty("schema", current);
        }
        return working;
    }
}
