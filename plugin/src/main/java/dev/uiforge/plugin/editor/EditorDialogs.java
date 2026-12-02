package dev.uiforge.plugin.editor;

import com.google.gson.JsonObject;
import dev.uiforge.plugin.dialog.Dialogs;
import dev.uiforge.plugin.project.Project;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.input.SingleOptionDialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.kyori.adventure.text.Component;

/** Builds the editor's Dialogs: toolbar, add-element, property panels, save prompt. Handlers live in EditorManager. */
public final class EditorDialogs {

    public static final String HANDLER = "editor";

    private EditorDialogs() {
    }

    private static SingleOptionDialogInput.OptionEntry option(String id, String display, boolean initial) {
        return SingleOptionDialogInput.OptionEntry.create(id, Component.text(display), initial);
    }

    private static List<SingleOptionDialogInput.OptionEntry> options(List<String> ids, String current) {
        List<SingleOptionDialogInput.OptionEntry> out = new ArrayList<>();
        boolean any = false;
        for (String id : ids) {
            boolean sel = id.equals(current);
            any |= sel;
            out.add(option(id, id, sel));
        }
        if (!any && !out.isEmpty()) {
            out.set(0, option(ids.get(0), ids.get(0), true));
        }
        return out;
    }

    public static Dialog toolbar(EditorSession session) {
        List<Map.Entry<Component, String>> buttons = new ArrayList<>();
        buttons.add(Map.entry(Component.text("Add image"), "add/image"));
        buttons.add(Map.entry(Component.text("Add text"), "add/text"));
        buttons.add(Map.entry(Component.text("Add button"), "add/button"));
        buttons.add(Map.entry(Component.text("Duplicate"), "duplicate"));
        buttons.add(Map.entry(Component.text("Delete"), "delete"));
        buttons.add(Map.entry(Component.text("Undo (" + session.document().undoDepth() + ")"), "undo"));
        buttons.add(Map.entry(Component.text("Redo (" + session.document().redoDepth() + ")"), "redo"));
        buttons.add(Map.entry(Component.text("Layer up"), "layer/up"));
        buttons.add(Map.entry(Component.text("Layer down"), "layer/down"));
        buttons.add(Map.entry(Component.text(session.snap() ? "Snap: on" : "Snap: off"), "snap"));
        buttons.add(Map.entry(Component.text(session.grid() ? "Grid: on" : "Grid: off"), "grid"));
        buttons.add(Map.entry(Component.text("Properties"), "props"));
        buttons.add(Map.entry(Component.text("Screen settings"), "screen"));
        buttons.add(Map.entry(Component.text("Save"), "save"));
        buttons.add(Map.entry(Component.text("Discard changes"), "discard"));
        buttons.add(Map.entry(Component.text("Web editor link"), "web"));
        String title = "Editing " + session.document().id() + (session.document().dirty() ? " *" : "");
        return Dialogs.menu(Component.text(title), List.of(Component.text(session.selected().map(s -> "Selected: " + s).orElse("Nothing selected"))),
                buttons, HANDLER, 2, Optional.of(Map.entry(Component.text("Back to editing"), "back")));
    }

    public static Dialog addElement(String type, Project project, String suggestedId) {
        List<DialogInput> inputs = new ArrayList<>();
        inputs.add(DialogInput.text("id", Component.text("Id")).initial(suggestedId).maxLength(64).width(200).build());
        if (!type.equals("text")) {
            List<String> images = new ArrayList<>(project.images().images().keySet());
            if (!images.isEmpty()) {
                inputs.add(DialogInput.singleOption("image", Component.text("Image"), options(images, images.get(0))).width(200).build());
            }
        }
        if (type.equals("text") || type.equals("button")) {
            inputs.add(DialogInput.text("text", Component.text(type.equals("text") ? "Text" : "Label")).initial("Text").maxLength(256).width(200).build());
        }
        if (type.equals("button")) {
            inputs.add(DialogInput.numberRange("width", Component.text("Width"), 4, 400).initial(96f).step(1f).width(200).build());
            inputs.add(DialogInput.numberRange("height", Component.text("Height"), 4, 200).initial(20f).step(1f).width(200).build());
        }
        return Dialog.create(b -> b.empty()
                .base(DialogBase.builder(Component.text("Add " + type))
                        .canCloseWithEscape(true)
                        .inputs(inputs)
                        .build())
                .type(DialogType.confirmation(
                        ActionButton.builder(Component.text("Add")).width(120).action(Dialogs.customClick(HANDLER, "added/" + type)).build(),
                        ActionButton.builder(Component.text("Cancel")).width(120).action(Dialogs.customClick(HANDLER, "back")).build())));
    }

    /** Property panel for one element. Field keys match the YAML keys. */
    public static Dialog properties(JsonObject element, Project project, boolean canEditActions) {
        String type = element.get("type").getAsString();
        List<DialogInput> inputs = new ArrayList<>();
        inputs.add(DialogInput.text("id", Component.text("Id")).initial(element.get("id").getAsString()).maxLength(64).width(200).build());
        inputs.add(DialogInput.singleOption("anchor", Component.text("Anchor"), options(List.of("TOP_LEFT", "TOP_CENTER", "TOP_RIGHT",
                "CENTER_LEFT", "CENTER", "CENTER_RIGHT", "BOTTOM_LEFT", "BOTTOM_CENTER", "BOTTOM_RIGHT"), str(element, "anchor", "CENTER"))).width(200).build());
        inputs.add(DialogInput.numberRange("x", Component.text("X"), -1024, 1024).initial((float) num(element, "x", 0)).step(1f).width(200).build());
        inputs.add(DialogInput.numberRange("y", Component.text("Y"), -1024, 1024).initial((float) num(element, "y", 0)).step(1f).width(200).build());
        inputs.add(DialogInput.numberRange("z", Component.text("Z (layer)"), -100, 100).initial((float) num(element, "z", 0)).step(1f).width(200).build());
        switch (type) {
            case "image" -> {
                List<String> images = new ArrayList<>(project.images().images().keySet());
                if (!images.isEmpty()) {
                    inputs.add(DialogInput.singleOption("image", Component.text("Image"), options(images, str(element, "image", images.get(0)))).width(200).build());
                }
                inputs.add(DialogInput.numberRange("scale", Component.text("Scale"), 0.25f, 4).initial((float) num(element, "scale", 1)).step(0.25f).width(200).build());
                inputs.add(DialogInput.numberRange("opacity", Component.text("Opacity"), 0.05f, 1).initial((float) num(element, "opacity", 1)).step(0.05f).width(200).build());
                inputs.add(DialogInput.text("tint", Component.text("Tint (#RRGGBB or empty)")).initial(str(element, "tint", "")).maxLength(7).width(200).build());
            }
            case "text" -> {
                inputs.add(DialogInput.text("text", Component.text("Text")).initial(str(element, "text", "")).maxLength(256).width(200).build());
                inputs.add(DialogInput.text("color", Component.text("Colour #RRGGBB")).initial(str(element, "color", "#FFFFFF")).maxLength(7).width(200).build());
                inputs.add(DialogInput.bool("shadow", Component.text("Shadow")).initial(bool(element, "shadow", false)).build());
                inputs.add(DialogInput.singleOption("align", Component.text("Align"), options(List.of("left", "center", "right"), str(element, "align", "center"))).width(200).build());
            }
            case "button" -> {
                List<String> images = new ArrayList<>(project.images().images().keySet());
                images.add(0, "(none)");
                inputs.add(DialogInput.singleOption("image", Component.text("Image"), options(images, str(element, "image", "(none)"))).width(200).build());
                inputs.add(DialogInput.numberRange("width", Component.text("Width"), 4, 400).initial((float) num(element, "width", 96)).step(1f).width(200).build());
                inputs.add(DialogInput.numberRange("height", Component.text("Height"), 4, 200).initial((float) num(element, "height", 20)).step(1f).width(200).build());
                JsonObject label = element.has("label") ? element.getAsJsonObject("label") : new JsonObject();
                inputs.add(DialogInput.text("label", Component.text("Label (empty = none)")).initial(str(label, "text", "")).maxLength(256).width(200).build());
                inputs.add(DialogInput.text("label_color", Component.text("Label colour")).initial(str(label, "color", "#FFFFFF")).maxLength(7).width(200).build());
                inputs.add(DialogInput.text("hover", Component.text("Hover image (empty = none)")).initial(
                        element.has("states") && element.getAsJsonObject("states").has("hover") ? str(element.getAsJsonObject("states").getAsJsonObject("hover"), "image", "") : "")
                        .maxLength(64).width(200).build());
                inputs.add(DialogInput.text("pressed", Component.text("Pressed image (empty = none)")).initial(
                        element.has("states") && element.getAsJsonObject("states").has("pressed") ? str(element.getAsJsonObject("states").getAsJsonObject("pressed"), "image", "") : "")
                        .maxLength(64).width(200).build());
                inputs.add(DialogInput.text("permission", Component.text("Permission (optional)")).initial(str(element, "permission", "")).maxLength(128).width(200).build());
                if (canEditActions) {
                    JsonObject actions = element.has("actions") ? element.getAsJsonObject("actions") : new JsonObject();
                    inputs.add(DialogInput.text("click", Component.text("Click actions: type:arg; ...")).initial(
                            ActionSyntax.format(actions.has("click") ? actions.getAsJsonArray("click") : null)).maxLength(512).width(200).build());
                }
            }
            default -> { }
        }
        inputs.add(DialogInput.text("visible_if", Component.text("Visible if (expression, optional)")).initial(str(element, "visible-if", "")).maxLength(256).width(200).build());
        inputs.add(DialogInput.bool("locked", Component.text("Locked in editor")).initial(bool(element, "locked", false)).build());
        return Dialog.create(b -> b.empty()
                .base(DialogBase.builder(Component.text("Properties: " + element.get("id").getAsString()))
                        .canCloseWithEscape(true)
                        .body(List.of(DialogBody.plainMessage(Component.text("Type: " + type), 300)))
                        .inputs(inputs)
                        .build())
                .type(DialogType.confirmation(
                        ActionButton.builder(Component.text("Apply")).width(120).action(Dialogs.customClick(HANDLER, "apply/" + element.get("id").getAsString())).build(),
                        ActionButton.builder(Component.text("Cancel")).width(120).action(Dialogs.customClick(HANDLER, "back")).build())));
    }

    public static Dialog screenSettings(JsonObject doc, Project project) {
        List<DialogInput> inputs = new ArrayList<>();
        inputs.add(DialogInput.text("title", Component.text("Title")).initial(str(doc, "title", "")).maxLength(128).width(200).build());
        JsonObject bg = doc.has("background") ? doc.getAsJsonObject("background") : new JsonObject();
        List<String> images = new ArrayList<>(project.images().images().keySet());
        images.add(0, "(none)");
        inputs.add(DialogInput.singleOption("bg_image", Component.text("Background image"), options(images, str(bg, "image", "(none)"))).width(200).build());
        inputs.add(DialogInput.text("bg_color", Component.text("Background colour #AARRGGBB (empty = none)")).initial(str(bg, "color", "")).maxLength(9).width(200).build());
        inputs.add(DialogInput.bool("opaque", Component.text("Opaque (hide the world)")).initial(bool(bg, "opaque", true)).build());
        inputs.add(DialogInput.text("permission", Component.text("Permission (optional)")).initial(str(doc, "permission", "")).maxLength(128).width(200).build());
        return Dialog.create(b -> b.empty()
                .base(DialogBase.builder(Component.text("Screen settings")).canCloseWithEscape(true).inputs(inputs).build())
                .type(DialogType.confirmation(
                        ActionButton.builder(Component.text("Apply")).width(120).action(Dialogs.customClick(HANDLER, "screen_apply")).build(),
                        ActionButton.builder(Component.text("Cancel")).width(120).action(Dialogs.customClick(HANDLER, "back")).build())));
    }

    public static Dialog unsavedPrompt(String id) {
        List<Map.Entry<Component, String>> buttons = List.of(
                Map.entry(Component.text("Save and exit"), "exit/save"),
                Map.entry(Component.text("Discard and exit"), "exit/discard"),
                Map.entry(Component.text("Keep editing"), "back"));
        return Dialogs.menu(Component.text("Unsaved changes"), List.of(Component.text(id + " has unsaved changes.")), buttons, HANDLER, 1,
                Optional.empty());
    }

    static String str(JsonObject o, String key, String def) {
        return o.has(key) && !o.get(key).isJsonNull() ? o.get(key).getAsString() : def;
    }

    static double num(JsonObject o, String key, double def) {
        return o.has(key) && !o.get(key).isJsonNull() ? o.get(key).getAsDouble() : def;
    }

    static boolean bool(JsonObject o, String key, boolean def) {
        return o.has(key) && !o.get(key).isJsonNull() ? o.get(key).getAsBoolean() : def;
    }
}
