package dev.uiforge.plugin.editor;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.uiforge.core.schema.ProjectLayout;
import dev.uiforge.core.schema.UiForgeSchema;
import dev.uiforge.core.schema.ValidationError;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * The document being edited: the raw JSON tree of the screen/HUD file (so unknown-but-valid fields survive) with
 * undo/redo snapshots. Every mutation goes through {@link #mutate}, which validates the result against the schema
 * and rolls back on failure, so the document is always valid.
 */
public final class EditorDocument {

    public static final int HISTORY = 50;

    private final ProjectLayout kind;
    private final String id;
    private JsonObject doc;
    private final Deque<JsonObject> undo = new ArrayDeque<>();
    private final Deque<JsonObject> redo = new ArrayDeque<>();
    private boolean dirty;
    private long revision;

    public EditorDocument(ProjectLayout kind, String id, JsonObject doc) {
        this.kind = kind;
        this.id = id;
        this.doc = doc.deepCopy();
    }

    public ProjectLayout kind() {
        return kind;
    }

    public String id() {
        return id;
    }

    /** Current document (do not modify; use {@link #mutate}). */
    public JsonObject json() {
        return doc;
    }

    public boolean dirty() {
        return dirty;
    }

    public long revision() {
        return revision;
    }

    public void markSaved() {
        dirty = false;
    }

    /**
     * Applies a change to a copy, validates, and commits. Returns the validation errors (empty on success).
     */
    public List<ValidationError> mutate(Consumer<JsonObject> change) {
        JsonObject copy = doc.deepCopy();
        try {
            change.accept(copy);
        } catch (RuntimeException e) {
            return List.of(new ValidationError("", "", e.getMessage() == null ? e.toString() : e.getMessage()));
        }
        List<ValidationError> errors = UiForgeSchema.validator().validate(copy, kind.ref());
        if (!errors.isEmpty()) {
            return errors;
        }
        undo.push(doc);
        while (undo.size() > HISTORY) {
            undo.removeLast();
        }
        redo.clear();
        doc = copy;
        dirty = true;
        revision++;
        return List.of();
    }

    public boolean undo() {
        if (undo.isEmpty()) {
            return false;
        }
        redo.push(doc);
        doc = undo.pop();
        dirty = true;
        revision++;
        return true;
    }

    public boolean redo() {
        if (redo.isEmpty()) {
            return false;
        }
        undo.push(doc);
        doc = redo.pop();
        dirty = true;
        revision++;
        return true;
    }

    public int undoDepth() {
        return undo.size();
    }

    public int redoDepth() {
        return redo.size();
    }

    // --- element helpers (operate on any document copy) -----------------------------------------------------------

    /** Finds the element object with this id, searching groups. */
    public static Optional<JsonObject> findElement(JsonObject doc, String elementId) {
        return find(doc.getAsJsonArray("elements"), elementId);
    }

    private static Optional<JsonObject> find(JsonArray array, String id) {
        if (array == null) {
            return Optional.empty();
        }
        for (JsonElement e : array) {
            JsonObject o = e.getAsJsonObject();
            if (o.has("id") && o.get("id").getAsString().equals(id)) {
                return Optional.of(o);
            }
            if (o.has("children")) {
                Optional<JsonObject> nested = find(o.getAsJsonArray("children"), id);
                if (nested.isPresent()) {
                    return nested;
                }
            }
        }
        return Optional.empty();
    }

    /** The array that directly contains the element (top level or a group's children). */
    public static Optional<JsonArray> containerOf(JsonObject doc, String elementId) {
        return container(doc.getAsJsonArray("elements"), elementId);
    }

    private static Optional<JsonArray> container(JsonArray array, String id) {
        if (array == null) {
            return Optional.empty();
        }
        for (JsonElement e : array) {
            JsonObject o = e.getAsJsonObject();
            if (o.has("id") && o.get("id").getAsString().equals(id)) {
                return Optional.of(array);
            }
            if (o.has("children")) {
                Optional<JsonArray> nested = container(o.getAsJsonArray("children"), id);
                if (nested.isPresent()) {
                    return nested;
                }
            }
        }
        return Optional.empty();
    }

    public static List<String> allIds(JsonObject doc) {
        List<String> out = new ArrayList<>();
        collectIds(doc.getAsJsonArray("elements"), out);
        return out;
    }

    private static void collectIds(JsonArray array, List<String> out) {
        if (array == null) {
            return;
        }
        for (JsonElement e : array) {
            JsonObject o = e.getAsJsonObject();
            if (o.has("id")) {
                out.add(o.get("id").getAsString());
            }
            if (o.has("children")) {
                collectIds(o.getAsJsonArray("children"), out);
            }
        }
    }

    /** A free id derived from {@code base}: base, base_2, base_3 ... */
    public static String freeId(JsonObject doc, String base) {
        List<String> ids = allIds(doc);
        String candidate = base;
        int n = 2;
        while (ids.contains(candidate)) {
            candidate = base + "_" + n++;
        }
        return candidate;
    }

    public static void removeElement(JsonObject doc, String elementId) {
        containerOf(doc, elementId).ifPresent(array -> {
            for (int i = 0; i < array.size(); i++) {
                JsonObject o = array.get(i).getAsJsonObject();
                if (o.has("id") && o.get("id").getAsString().equals(elementId)) {
                    array.remove(i);
                    return;
                }
            }
        });
    }

    /** Moves the element one step towards the front (+1) or back (-1) of its container. */
    public static boolean reorder(JsonObject doc, String elementId, int direction) {
        Optional<JsonArray> containerOpt = containerOf(doc, elementId);
        if (containerOpt.isEmpty()) {
            return false;
        }
        JsonArray array = containerOpt.get();
        for (int i = 0; i < array.size(); i++) {
            JsonObject o = array.get(i).getAsJsonObject();
            if (o.has("id") && o.get("id").getAsString().equals(elementId)) {
                int j = i + direction;
                if (j < 0 || j >= array.size()) {
                    return false;
                }
                JsonElement other = array.get(j);
                array.set(j, o);
                array.set(i, other);
                return true;
            }
        }
        return false;
    }
}
