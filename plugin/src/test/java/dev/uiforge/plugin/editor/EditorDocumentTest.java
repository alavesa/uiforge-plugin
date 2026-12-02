package dev.uiforge.plugin.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.uiforge.core.schema.ProjectLayout;
import dev.uiforge.core.schema.ValidationError;
import java.util.List;
import org.junit.jupiter.api.Test;

class EditorDocumentTest {

    private static JsonObject doc() {
        return JsonParser.parseString("{\"schema\":1,\"type\":\"screen\",\"id\":\"s\",\"elements\":["
                + "{\"id\":\"a\",\"type\":\"text\",\"text\":\"A\",\"x\":10,\"y\":10},"
                + "{\"id\":\"g\",\"type\":\"group\",\"children\":[{\"id\":\"b\",\"type\":\"text\",\"text\":\"B\"}]},"
                + "{\"id\":\"c\",\"type\":\"text\",\"text\":\"C\"}]}").getAsJsonObject();
    }

    @Test
    void mutationsValidateAndRollBack() {
        EditorDocument d = new EditorDocument(ProjectLayout.SCREEN, "s", doc());
        assertFalse(d.dirty());
        List<ValidationError> ok = d.mutate(j -> EditorDocument.findElement(j, "a").orElseThrow().addProperty("x", 42));
        assertTrue(ok.isEmpty());
        assertTrue(d.dirty());
        assertEquals(42, EditorDocument.findElement(d.json(), "a").orElseThrow().get("x").getAsInt());
        List<ValidationError> bad = d.mutate(j -> EditorDocument.findElement(j, "a").orElseThrow().addProperty("x", 99999));
        assertFalse(bad.isEmpty(), "schema rejects x > 4096");
        assertEquals(42, EditorDocument.findElement(d.json(), "a").orElseThrow().get("x").getAsInt(), "rolled back");
        List<ValidationError> thrown = d.mutate(j -> { throw new IllegalArgumentException("nope"); });
        assertEquals("nope", thrown.get(0).message());
        assertEquals(1, d.revision());
    }

    @Test
    void undoRedoChain() {
        EditorDocument d = new EditorDocument(ProjectLayout.SCREEN, "s", doc());
        d.mutate(j -> EditorDocument.findElement(j, "a").orElseThrow().addProperty("x", 1));
        d.mutate(j -> EditorDocument.findElement(j, "a").orElseThrow().addProperty("x", 2));
        assertEquals(2, d.undoDepth());
        assertTrue(d.undo());
        assertEquals(1, EditorDocument.findElement(d.json(), "a").orElseThrow().get("x").getAsInt());
        assertTrue(d.redo());
        assertEquals(2, EditorDocument.findElement(d.json(), "a").orElseThrow().get("x").getAsInt());
        assertTrue(d.undo());
        assertTrue(d.undo());
        assertEquals(10, EditorDocument.findElement(d.json(), "a").orElseThrow().get("x").getAsInt());
        assertFalse(d.undo());
        d.mutate(j -> EditorDocument.findElement(j, "a").orElseThrow().addProperty("x", 3));
        assertEquals(0, d.redoDepth(), "a new edit clears redo");
        for (int i = 0; i < 80; i++) {
            final int v = i;
            d.mutate(j -> EditorDocument.findElement(j, "a").orElseThrow().addProperty("x", v));
        }
        assertEquals(EditorDocument.HISTORY, d.undoDepth(), "history is bounded");
    }

    @Test
    void elementHelpersSearchGroups() {
        JsonObject j = doc();
        assertTrue(EditorDocument.findElement(j, "b").isPresent(), "nested in group");
        assertEquals(List.of("a", "g", "b", "c"), EditorDocument.allIds(j));
        assertEquals("a_2", EditorDocument.freeId(j, "a"));
        assertEquals("x", EditorDocument.freeId(j, "x"));
        assertEquals(1, EditorDocument.containerOf(j, "b").orElseThrow().size());
        assertTrue(EditorDocument.reorder(j, "a", 1));
        assertEquals(List.of("g", "b", "a", "c"), EditorDocument.allIds(j));
        assertFalse(EditorDocument.reorder(j, "c", 1), "already last");
        EditorDocument.removeElement(j, "b");
        assertTrue(EditorDocument.findElement(j, "b").isEmpty());
        EditorDocument.removeElement(j, "missing");
    }
}
