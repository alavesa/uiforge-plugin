package dev.uiforge.plugin.editor;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.List;

/**
 * One-line action syntax for Dialog text inputs: {@code type:argument; type:argument}. Types: command, console
 * (run-as-console), open (open-screen), close, sound[:pitch], message. Example:
 * {@code sound:minecraft:ui.button.click; command:warp lobby; close}.
 */
public final class ActionSyntax {

    private ActionSyntax() {
    }

    public static JsonArray parse(String line) {
        JsonArray out = new JsonArray();
        if (line == null || line.isBlank()) {
            return out;
        }
        for (String raw : line.split(";")) {
            String part = raw.trim();
            if (part.isEmpty()) {
                continue;
            }
            int colon = part.indexOf(':');
            String type = (colon < 0 ? part : part.substring(0, colon)).trim().toLowerCase(java.util.Locale.ROOT);
            String arg = colon < 0 ? "" : part.substring(colon + 1).trim();
            JsonObject a = new JsonObject();
            switch (type) {
                case "command" -> {
                    a.addProperty("type", "command");
                    a.addProperty("command", arg);
                }
                case "console" -> {
                    a.addProperty("type", "run-as-console");
                    a.addProperty("command", arg);
                }
                case "open" -> {
                    a.addProperty("type", "open-screen");
                    a.addProperty("screen", arg);
                }
                case "close" -> a.addProperty("type", "close");
                case "sound" -> {
                    a.addProperty("type", "sound");
                    // sound:minecraft:ui.button.click or sound:minecraft:ui.button.click@1.4 (pitch)
                    int at = arg.lastIndexOf('@');
                    a.addProperty("sound", at < 0 ? arg : arg.substring(0, at));
                    if (at >= 0) {
                        a.addProperty("pitch", Double.parseDouble(arg.substring(at + 1)));
                    }
                }
                case "message" -> {
                    a.addProperty("type", "message");
                    a.addProperty("text", arg);
                }
                default -> throw new IllegalArgumentException("unknown action type '" + type + "' (command, console, open, close, sound, message)");
            }
            out.add(a);
        }
        return out;
    }

    public static String format(JsonArray actions) {
        if (actions == null) {
            return "";
        }
        List<String> parts = new ArrayList<>();
        for (var e : actions) {
            JsonObject a = e.getAsJsonObject();
            String type = a.get("type").getAsString();
            parts.add(switch (type) {
                case "command" -> "command:" + a.get("command").getAsString();
                case "run-as-console" -> "console:" + a.get("command").getAsString();
                case "open-screen" -> "open:" + a.get("screen").getAsString();
                case "close" -> "close";
                case "sound" -> "sound:" + a.get("sound").getAsString() + (a.has("pitch") ? "@" + a.get("pitch").getAsString() : "");
                case "message" -> "message:" + a.get("text").getAsString();
                default -> type;
            });
        }
        return String.join("; ", parts);
    }
}
