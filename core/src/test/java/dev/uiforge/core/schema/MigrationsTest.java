package dev.uiforge.core.schema;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

class MigrationsTest {

    @Test
    void currentVersionPassesThroughUnchanged() {
        JsonObject doc = JsonParser.parseString("{\"schema\":1,\"id\":\"a\"}").getAsJsonObject();
        JsonObject out = new Migrations(1).migrate(doc);
        assertEquals(doc, out);
    }

    @Test
    void newerDocumentsAreRejected() {
        JsonObject doc = JsonParser.parseString("{\"schema\":2}").getAsJsonObject();
        assertThrows(Migrations.UnsupportedSchemaVersion.class, () -> new Migrations(1).migrate(doc));
    }

    @Test
    void chainedMigrationsRunInOrderAndDoNotMutateInput() {
        Migrations m = new Migrations(3)
                .register(d -> { d.addProperty("renamed", d.remove("old").getAsString()); return d; })
                .register(d -> { d.addProperty("extra", true); return d; });
        JsonObject doc = JsonParser.parseString("{\"schema\":1,\"old\":\"v\"}").getAsJsonObject();
        JsonObject out = m.migrate(doc);
        assertEquals(3, out.get("schema").getAsInt());
        assertEquals("v", out.get("renamed").getAsString());
        assertEquals(true, out.get("extra").getAsBoolean());
        assertFalse(out.has("old"));
        assertEquals("v", doc.get("old").getAsString(), "input must not be modified");
        assertEquals(1, doc.get("schema").getAsInt());
    }

    @Test
    void legacyDocumentsWithoutSchemaKeyAreVersionOne() {
        JsonObject doc = JsonParser.parseString("{\"id\":\"a\"}").getAsJsonObject();
        assertEquals(1, Migrations.versionOf(doc));
        assertEquals(1, new Migrations(1).migrate(doc).get("schema").getAsInt());
    }
}
