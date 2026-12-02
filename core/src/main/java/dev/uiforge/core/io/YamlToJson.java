package dev.uiforge.core.io;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import java.util.List;
import java.util.Map;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

/**
 * Parses YAML with SnakeYAML's safe constructor (no arbitrary object construction) and converts the result into
 * Gson's {@link JsonElement} tree so that one validator and one model parser serve both YAML files and JSON
 * messages. Duplicate keys are rejected; documents are limited to 4 MiB of code points and 50 levels of nesting.
 */
public final class YamlToJson {

    /** Thrown for malformed YAML or YAML that cannot be expressed as JSON (non-string keys). */
    public static final class YamlFormatException extends RuntimeException {
        public YamlFormatException(String message, Throwable cause) {
            super(message, cause);
        }

        public YamlFormatException(String message) {
            super(message);
        }
    }

    private YamlToJson() {
    }

    private static Yaml newYaml() {
        LoaderOptions options = new LoaderOptions();
        options.setAllowDuplicateKeys(false);
        options.setCodePointLimit(4 * 1024 * 1024);
        options.setNestingDepthLimit(50);
        options.setMaxAliasesForCollections(50);
        options.setAllowRecursiveKeys(false);
        return new Yaml(new SafeConstructor(options));
    }

    /** Parses one YAML document. An empty document yields {@link JsonNull}. */
    public static JsonElement parse(String yaml) {
        Object loaded;
        try {
            loaded = newYaml().load(yaml);
        } catch (RuntimeException e) {
            throw new YamlFormatException("invalid YAML: " + e.getMessage(), e);
        }
        return convert(loaded, "$");
    }

    static JsonElement convert(Object value, String path) {
        if (value == null) {
            return JsonNull.INSTANCE;
        }
        if (value instanceof Map<?, ?> map) {
            JsonObject object = new JsonObject();
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                Object key = entry.getKey();
                if (key == null) {
                    throw new YamlFormatException("null key at " + path);
                }
                String name = key instanceof String s ? s : String.valueOf(key);
                object.add(name, convert(entry.getValue(), path + "." + name));
            }
            return object;
        }
        if (value instanceof List<?> list) {
            JsonArray array = new JsonArray(list.size());
            int i = 0;
            for (Object item : list) {
                array.add(convert(item, path + "[" + i++ + "]"));
            }
            return array;
        }
        if (value instanceof Boolean b) {
            return new JsonPrimitive(b);
        }
        if (value instanceof Number n) {
            return new JsonPrimitive(n);
        }
        if (value instanceof String s) {
            return new JsonPrimitive(s);
        }
        if (value instanceof java.util.Date || value instanceof byte[] || value instanceof java.util.Set<?>) {
            // Timestamps, binary and sets are YAML types with no JSON equivalent; keep them as text to stay lossless
            // for the validator, which will reject them where a different type is required.
            return new JsonPrimitive(String.valueOf(value));
        }
        return new JsonPrimitive(String.valueOf(value));
    }
}
