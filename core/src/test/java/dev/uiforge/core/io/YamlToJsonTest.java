package dev.uiforge.core.io;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonElement;
import org.junit.jupiter.api.Test;

class YamlToJsonTest {

    @Test
    void scalarsKeepTheirJsonTypes() {
        JsonElement e = YamlToJson.parse("a: 1\nb: 1.5\nc: true\nd: text\ne: \"7\"\nf: ~\ng: 0x10\n");
        assertEquals(1, e.getAsJsonObject().get("a").getAsInt());
        assertTrue(e.getAsJsonObject().get("a").getAsJsonPrimitive().isNumber());
        assertEquals(1.5, e.getAsJsonObject().get("b").getAsDouble());
        assertTrue(e.getAsJsonObject().get("c").getAsBoolean());
        assertTrue(e.getAsJsonObject().get("d").getAsJsonPrimitive().isString());
        assertTrue(e.getAsJsonObject().get("e").getAsJsonPrimitive().isString(), "quoted number stays a string");
        assertTrue(e.getAsJsonObject().get("f").isJsonNull());
        assertEquals(16, e.getAsJsonObject().get("g").getAsInt());
    }

    @Test
    void nestedListsAndMapsWithNumericKeys() {
        JsonElement e = YamlToJson.parse("spaces:\n  1: 57359\n  -1: 57360\nlist:\n  - {x: 1}\n  - [1, 2]\n");
        assertEquals(57360, e.getAsJsonObject().getAsJsonObject("spaces").get("-1").getAsInt());
        assertEquals(2, e.getAsJsonObject().getAsJsonArray("list").get(1).getAsJsonArray().get(1).getAsInt());
    }

    @Test
    void duplicateKeysAndTagsAreRejected() {
        assertThrows(YamlToJson.YamlFormatException.class, () -> YamlToJson.parse("a: 1\na: 2\n"));
        assertThrows(YamlToJson.YamlFormatException.class, () -> YamlToJson.parse("a: !!java.io.File x\n"));
        assertThrows(YamlToJson.YamlFormatException.class, () -> YamlToJson.parse("a: [unclosed\n"));
    }

    @Test
    void emptyDocumentIsNull() {
        assertTrue(YamlToJson.parse("").isJsonNull());
        assertTrue(YamlToJson.parse("# only a comment\n").isJsonNull());
    }
}
