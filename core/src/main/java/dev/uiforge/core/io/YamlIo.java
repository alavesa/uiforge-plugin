package dev.uiforge.core.io;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import org.yaml.snakeyaml.representer.Representer;

/** Reads YAML files into Gson trees and writes Gson trees as block-style YAML with stable key order. */
public final class YamlIo {

    private YamlIo() {
    }

    public static JsonElement read(Path file) throws IOException {
        return YamlToJson.parse(Files.readString(file, StandardCharsets.UTF_8));
    }

    /** Writes atomically. Keys keep the order of the JsonObject (callers build objects in schema order). */
    public static void write(Path file, JsonElement document, String headerComment) throws IOException {
        AtomicFiles.writeString(file, dump(document, headerComment));
    }

    public static String dump(JsonElement document, String headerComment) {
        DumperOptions options = new DumperOptions();
        options.setDefaultFlowStyle(DumperOptions.FlowStyle.BLOCK);
        options.setIndent(2);
        options.setPrettyFlow(true);
        options.setLineBreak(DumperOptions.LineBreak.UNIX);
        options.setSplitLines(false);
        Yaml yaml = new Yaml(new SafeConstructor(new LoaderOptions()), new Representer(options), options);
        StringBuilder sb = new StringBuilder();
        if (headerComment != null && !headerComment.isEmpty()) {
            for (String line : headerComment.split("\n")) {
                sb.append("# ").append(line).append('\n');
            }
        }
        sb.append(yaml.dump(toPlain(document)));
        return sb.toString();
    }

    static Object toPlain(JsonElement e) {
        if (e == null || e.isJsonNull()) {
            return null;
        }
        if (e.isJsonObject()) {
            Map<String, Object> map = new LinkedHashMap<>();
            for (Map.Entry<String, JsonElement> entry : ((JsonObject) e).entrySet()) {
                map.put(entry.getKey(), toPlain(entry.getValue()));
            }
            return map;
        }
        if (e.isJsonArray()) {
            List<Object> list = new ArrayList<>();
            for (JsonElement item : (JsonArray) e) {
                list.add(toPlain(item));
            }
            return list;
        }
        JsonPrimitive p = e.getAsJsonPrimitive();
        if (p.isBoolean()) {
            return p.getAsBoolean();
        }
        if (p.isNumber()) {
            BigDecimal d = p.getAsBigDecimal();
            if (d.stripTrailingZeros().scale() <= 0 && d.abs().compareTo(BigDecimal.valueOf(Long.MAX_VALUE)) < 0) {
                long l = d.longValueExact();
                return l >= Integer.MIN_VALUE && l <= Integer.MAX_VALUE ? (Object) (int) l : (Object) l;
            }
            return d.doubleValue();
        }
        return p.getAsString();
    }
}
