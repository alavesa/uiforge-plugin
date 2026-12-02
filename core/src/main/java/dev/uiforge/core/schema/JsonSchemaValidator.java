package dev.uiforge.core.schema;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * A JSON Schema (draft 2020-12) validator for exactly the keyword subset that {@code schema/uiforge.schema.json}
 * commits to in its description. Anything outside the subset makes construction fail, so a schema edit that would
 * silently validate differently in the browser (Ajv) is caught by the build.
 *
 * <p>Supported: {@code type, enum, const, properties, required, additionalProperties, propertyNames,
 * patternProperties, items, prefixItems, minItems, maxItems, uniqueItems, minimum, maximum, exclusiveMinimum,
 * exclusiveMaximum, multipleOf, minLength, maxLength, pattern, oneOf, anyOf, allOf, not, if, then, else, $ref
 * (local pointers, optionally prefixed with the schema {@code $id}), $defs}. Annotations ({@code title,
 * description, default, examples, $schema, $id, $comment} and {@code x-} extensions) are ignored.</p>
 *
 * <p>Error reporting follows Ajv's shape: instance pointer, schema pointer, message. Thread-safe after construction.</p>
 */
public final class JsonSchemaValidator {

    private static final Set<String> SUPPORTED = Set.of(
            "type", "enum", "const", "properties", "required", "additionalProperties", "propertyNames",
            "patternProperties", "items", "prefixItems", "minItems", "maxItems", "uniqueItems", "minimum", "maximum",
            "exclusiveMinimum", "exclusiveMaximum", "multipleOf", "minLength", "maxLength", "pattern", "oneOf",
            "anyOf", "allOf", "not", "if", "then", "else", "$ref", "$defs");
    private static final Set<String> ANNOTATIONS = Set.of(
            "title", "description", "default", "examples", "$schema", "$id", "$comment", "deprecated", "readOnly",
            "writeOnly");

    private final JsonObject root;
    private final String id;
    private final Map<String, Pattern> patterns = new HashMap<>();

    public JsonSchemaValidator(JsonObject schema) {
        this.root = schema;
        this.id = schema.has("$id") ? schema.get("$id").getAsString() : "";
        lint(schema, "#");
    }

    /** The schema's {@code $id}, or an empty string. */
    public String id() {
        return id;
    }

    /** Validates {@code document} against the whole schema. */
    public List<ValidationError> validate(JsonElement document) {
        return validate(document, "#");
    }

    /** Validates {@code document} against the sub-schema at {@code ref}, e.g. {@code #/$defs/screenFile}. */
    public List<ValidationError> validate(JsonElement document, String ref) {
        List<ValidationError> errors = new ArrayList<>();
        JsonElement schema = resolve(ref);
        validate(document, schema, "", pointerOf(ref), errors);
        return errors;
    }

    // --- linting ---------------------------------------------------------------------------------------------------

    private void lint(JsonElement node, String path) {
        if (node.isJsonArray()) {
            int i = 0;
            for (JsonElement item : node.getAsJsonArray()) {
                lint(item, path + "/" + i++);
            }
            return;
        }
        if (!node.isJsonObject()) {
            return;
        }
        JsonObject object = node.getAsJsonObject();
        for (Map.Entry<String, JsonElement> entry : object.entrySet()) {
            String keyword = entry.getKey();
            if (keyword.startsWith("x-") || ANNOTATIONS.contains(keyword)) {
                continue;
            }
            if (!SUPPORTED.contains(keyword)) {
                throw new SchemaException("unsupported keyword '" + keyword + "' at " + path
                        + " (not in the UIForge schema subset; see ADR 0004)");
            }
            switch (keyword) {
                case "properties", "patternProperties", "$defs" -> {
                    for (Map.Entry<String, JsonElement> sub : entry.getValue().getAsJsonObject().entrySet()) {
                        lint(sub.getValue(), path + "/" + keyword + "/" + sub.getKey());
                    }
                    if (keyword.equals("patternProperties")) {
                        for (String p : entry.getValue().getAsJsonObject().keySet()) {
                            pattern(p, path);
                        }
                    }
                }
                case "pattern" -> pattern(entry.getValue().getAsString(), path);
                case "$ref" -> resolve(entry.getValue().getAsString());
                // Plain values, not sub-schemas: never descend into them.
                case "enum", "const", "required", "type", "minimum", "maximum", "exclusiveMinimum", "exclusiveMaximum",
                     "multipleOf", "minLength", "maxLength", "minItems", "maxItems", "uniqueItems" -> { }
                default -> lint(entry.getValue(), path + "/" + keyword);
            }
        }
    }

    private Pattern pattern(String regex, String path) {
        return patterns.computeIfAbsent(regex, r -> {
            try {
                // ECMAScript patterns in the schema are plain enough to compile as Java regexes; unicode escapes agree.
                return Pattern.compile(r);
            } catch (PatternSyntaxException e) {
                throw new SchemaException("bad pattern '" + r + "' at " + path + ": " + e.getDescription());
            }
        });
    }

    // --- $ref ------------------------------------------------------------------------------------------------------

    private static String pointerOf(String ref) {
        int hash = ref.indexOf('#');
        return hash < 0 ? "#" : ref.substring(hash);
    }

    private JsonElement resolve(String ref) {
        String base = ref;
        int hash = ref.indexOf('#');
        String pointer = "";
        if (hash >= 0) {
            base = ref.substring(0, hash);
            pointer = ref.substring(hash + 1);
        }
        if (!base.isEmpty() && !base.equals(id)) {
            throw new SchemaException("external $ref not supported: " + ref);
        }
        JsonElement current = root;
        if (pointer.isEmpty()) {
            return current;
        }
        if (!pointer.startsWith("/")) {
            throw new SchemaException("bad JSON pointer in $ref: " + ref);
        }
        for (String rawToken : pointer.substring(1).split("/", -1)) {
            String token = rawToken.replace("~1", "/").replace("~0", "~");
            if (current.isJsonObject() && current.getAsJsonObject().has(token)) {
                current = current.getAsJsonObject().get(token);
            } else if (current.isJsonArray()) {
                try {
                    current = current.getAsJsonArray().get(Integer.parseInt(token));
                } catch (NumberFormatException | IndexOutOfBoundsException e) {
                    throw new SchemaException("unresolvable $ref: " + ref);
                }
            } else {
                throw new SchemaException("unresolvable $ref: " + ref);
            }
        }
        return current;
    }

    // --- validation ----------------------------------------------------------------------------------------------

    private void validate(JsonElement instance, JsonElement schema, String instancePath, String schemaPath,
                          List<ValidationError> errors) {
        if (schema.isJsonPrimitive() && schema.getAsJsonPrimitive().isBoolean()) {
            if (!schema.getAsBoolean()) {
                errors.add(new ValidationError(instancePath, schemaPath, "schema forbids this value"));
            }
            return;
        }
        JsonObject s = schema.getAsJsonObject();

        if (s.has("$ref")) {
            String ref = s.get("$ref").getAsString();
            validate(instance, resolve(ref), instancePath, pointerOf(ref), errors);
        }
        if (s.has("type") && !typeMatches(instance, s.get("type"))) {
            errors.add(new ValidationError(instancePath, schemaPath + "/type", "must be " + typeName(s.get("type"))));
            return; // further keyword checks are meaningless on the wrong type
        }
        if (s.has("enum")) {
            boolean found = false;
            for (JsonElement option : s.getAsJsonArray("enum")) {
                if (jsonEquals(option, instance)) {
                    found = true;
                    break;
                }
            }
            if (!found) {
                errors.add(new ValidationError(instancePath, schemaPath + "/enum",
                        "must be one of " + s.get("enum")));
            }
        }
        if (s.has("const") && !jsonEquals(s.get("const"), instance)) {
            errors.add(new ValidationError(instancePath, schemaPath + "/const", "must be " + s.get("const")));
        }

        if (instance.isJsonObject()) {
            validateObject(instance.getAsJsonObject(), s, instancePath, schemaPath, errors);
        } else if (instance.isJsonArray()) {
            validateArray(instance.getAsJsonArray(), s, instancePath, schemaPath, errors);
        } else if (instance.isJsonPrimitive()) {
            JsonPrimitive p = instance.getAsJsonPrimitive();
            if (p.isString()) {
                validateString(p.getAsString(), s, instancePath, schemaPath, errors);
            } else if (p.isNumber()) {
                validateNumber(p.getAsBigDecimal(), s, instancePath, schemaPath, errors);
            }
        }

        if (s.has("allOf")) {
            int i = 0;
            for (JsonElement sub : s.getAsJsonArray("allOf")) {
                validate(instance, sub, instancePath, schemaPath + "/allOf/" + i++, errors);
            }
        }
        if (s.has("anyOf")) {
            List<ValidationError> collected = new ArrayList<>();
            boolean ok = false;
            int i = 0;
            for (JsonElement sub : s.getAsJsonArray("anyOf")) {
                List<ValidationError> branch = new ArrayList<>();
                validate(instance, sub, instancePath, schemaPath + "/anyOf/" + i++, branch);
                if (branch.isEmpty()) {
                    ok = true;
                    break;
                }
                collected.addAll(branch);
            }
            if (!ok) {
                errors.add(new ValidationError(instancePath, schemaPath + "/anyOf", "must match a schema in anyOf"));
                errors.addAll(collected);
            }
        }
        if (s.has("oneOf")) {
            int matches = 0;
            List<ValidationError> collected = new ArrayList<>();
            int i = 0;
            for (JsonElement sub : s.getAsJsonArray("oneOf")) {
                List<ValidationError> branch = new ArrayList<>();
                validate(instance, sub, instancePath, schemaPath + "/oneOf/" + i++, branch);
                if (branch.isEmpty()) {
                    matches++;
                } else {
                    collected.addAll(branch);
                }
            }
            if (matches != 1) {
                errors.add(new ValidationError(instancePath, schemaPath + "/oneOf",
                        matches == 0 ? "must match exactly one schema in oneOf (matched none)"
                                     : "must match exactly one schema in oneOf (matched " + matches + ")"));
                if (matches == 0) {
                    errors.addAll(collected);
                }
            }
        }
        if (s.has("not")) {
            List<ValidationError> branch = new ArrayList<>();
            validate(instance, s.get("not"), instancePath, schemaPath + "/not", branch);
            if (branch.isEmpty()) {
                errors.add(new ValidationError(instancePath, schemaPath + "/not", "must not be valid"));
            }
        }
        if (s.has("if")) {
            List<ValidationError> branch = new ArrayList<>();
            validate(instance, s.get("if"), instancePath, schemaPath + "/if", branch);
            if (branch.isEmpty()) {
                if (s.has("then")) {
                    validate(instance, s.get("then"), instancePath, schemaPath + "/then", errors);
                }
            } else if (s.has("else")) {
                validate(instance, s.get("else"), instancePath, schemaPath + "/else", errors);
            }
        }
    }

    private void validateObject(JsonObject o, JsonObject s, String ip, String sp, List<ValidationError> errors) {
        if (s.has("required")) {
            for (JsonElement req : s.getAsJsonArray("required")) {
                if (!o.has(req.getAsString())) {
                    errors.add(new ValidationError(ip, sp + "/required",
                            "must have required property '" + req.getAsString() + "'"));
                }
            }
        }
        JsonObject properties = s.has("properties") ? s.getAsJsonObject("properties") : null;
        JsonObject patternProperties = s.has("patternProperties") ? s.getAsJsonObject("patternProperties") : null;
        for (Map.Entry<String, JsonElement> entry : o.entrySet()) {
            String name = entry.getKey();
            String childPath = ip + "/" + escape(name);
            boolean covered = false;
            if (properties != null && properties.has(name)) {
                covered = true;
                validate(entry.getValue(), properties.get(name), childPath, sp + "/properties/" + escape(name), errors);
            }
            if (patternProperties != null) {
                for (Map.Entry<String, JsonElement> pp : patternProperties.entrySet()) {
                    if (pattern(pp.getKey(), sp).matcher(name).find()) {
                        covered = true;
                        validate(entry.getValue(), pp.getValue(), childPath,
                                sp + "/patternProperties/" + escape(pp.getKey()), errors);
                    }
                }
            }
            if (!covered && s.has("additionalProperties")) {
                JsonElement ap = s.get("additionalProperties");
                if (ap.isJsonPrimitive() && ap.getAsJsonPrimitive().isBoolean()) {
                    if (!ap.getAsBoolean()) {
                        errors.add(new ValidationError(ip, sp + "/additionalProperties",
                                "must NOT have additional properties ('" + name + "')"));
                    }
                } else {
                    validate(entry.getValue(), ap, childPath, sp + "/additionalProperties", errors);
                }
            }
            if (s.has("propertyNames")) {
                List<ValidationError> nameErrors = new ArrayList<>();
                validate(new JsonPrimitive(name), s.get("propertyNames"), childPath, sp + "/propertyNames", nameErrors);
                if (!nameErrors.isEmpty()) {
                    errors.add(new ValidationError(ip, sp + "/propertyNames",
                            "property name '" + name + "' is not allowed: " + nameErrors.get(0).message()));
                }
            }
        }
    }

    private void validateArray(JsonArray a, JsonObject s, String ip, String sp, List<ValidationError> errors) {
        if (s.has("minItems") && a.size() < s.get("minItems").getAsInt()) {
            errors.add(new ValidationError(ip, sp + "/minItems", "must have at least " + s.get("minItems") + " items"));
        }
        if (s.has("maxItems") && a.size() > s.get("maxItems").getAsInt()) {
            errors.add(new ValidationError(ip, sp + "/maxItems", "must have at most " + s.get("maxItems") + " items"));
        }
        if (s.has("uniqueItems") && s.get("uniqueItems").getAsBoolean()) {
            for (int i = 0; i < a.size(); i++) {
                for (int j = i + 1; j < a.size(); j++) {
                    if (jsonEquals(a.get(i), a.get(j))) {
                        errors.add(new ValidationError(ip, sp + "/uniqueItems",
                                "must have unique items (items " + i + " and " + j + " are equal)"));
                        i = a.size();
                        break;
                    }
                }
            }
        }
        int prefix = 0;
        if (s.has("prefixItems")) {
            JsonArray prefixItems = s.getAsJsonArray("prefixItems");
            for (int i = 0; i < Math.min(prefixItems.size(), a.size()); i++) {
                validate(a.get(i), prefixItems.get(i), ip + "/" + i, sp + "/prefixItems/" + i, errors);
            }
            prefix = prefixItems.size();
        }
        if (s.has("items")) {
            for (int i = prefix; i < a.size(); i++) {
                validate(a.get(i), s.get("items"), ip + "/" + i, sp + "/items", errors);
            }
        }
    }

    private void validateString(String v, JsonObject s, String ip, String sp, List<ValidationError> errors) {
        int length = v.codePointCount(0, v.length());
        if (s.has("minLength") && length < s.get("minLength").getAsInt()) {
            errors.add(new ValidationError(ip, sp + "/minLength",
                    "must NOT have fewer than " + s.get("minLength") + " characters"));
        }
        if (s.has("maxLength") && length > s.get("maxLength").getAsInt()) {
            errors.add(new ValidationError(ip, sp + "/maxLength",
                    "must NOT have more than " + s.get("maxLength") + " characters"));
        }
        if (s.has("pattern") && !pattern(s.get("pattern").getAsString(), sp).matcher(v).find()) {
            errors.add(new ValidationError(ip, sp + "/pattern", "must match pattern \"" + s.get("pattern").getAsString() + "\""));
        }
    }

    private void validateNumber(BigDecimal v, JsonObject s, String ip, String sp, List<ValidationError> errors) {
        if (s.has("minimum") && v.compareTo(s.get("minimum").getAsBigDecimal()) < 0) {
            errors.add(new ValidationError(ip, sp + "/minimum", "must be >= " + s.get("minimum")));
        }
        if (s.has("maximum") && v.compareTo(s.get("maximum").getAsBigDecimal()) > 0) {
            errors.add(new ValidationError(ip, sp + "/maximum", "must be <= " + s.get("maximum")));
        }
        if (s.has("exclusiveMinimum") && v.compareTo(s.get("exclusiveMinimum").getAsBigDecimal()) <= 0) {
            errors.add(new ValidationError(ip, sp + "/exclusiveMinimum", "must be > " + s.get("exclusiveMinimum")));
        }
        if (s.has("exclusiveMaximum") && v.compareTo(s.get("exclusiveMaximum").getAsBigDecimal()) >= 0) {
            errors.add(new ValidationError(ip, sp + "/exclusiveMaximum", "must be < " + s.get("exclusiveMaximum")));
        }
        if (s.has("multipleOf")) {
            BigDecimal divisor = s.get("multipleOf").getAsBigDecimal();
            if (divisor.signum() > 0 && v.remainder(divisor).compareTo(BigDecimal.ZERO) != 0) {
                errors.add(new ValidationError(ip, sp + "/multipleOf", "must be multiple of " + divisor));
            }
        }
    }

    // --- helpers ---------------------------------------------------------------------------------------------------

    private static boolean typeMatches(JsonElement instance, JsonElement type) {
        if (type.isJsonArray()) {
            for (JsonElement t : type.getAsJsonArray()) {
                if (typeMatches(instance, t)) {
                    return true;
                }
            }
            return false;
        }
        return switch (type.getAsString()) {
            case "object" -> instance.isJsonObject();
            case "array" -> instance.isJsonArray();
            case "string" -> instance.isJsonPrimitive() && instance.getAsJsonPrimitive().isString();
            case "boolean" -> instance.isJsonPrimitive() && instance.getAsJsonPrimitive().isBoolean();
            case "number" -> instance.isJsonPrimitive() && instance.getAsJsonPrimitive().isNumber();
            case "integer" -> instance.isJsonPrimitive() && instance.getAsJsonPrimitive().isNumber()
                    && isIntegral(instance.getAsBigDecimal());
            case "null" -> instance.isJsonNull();
            default -> throw new SchemaException("unknown type " + type);
        };
    }

    private static boolean isIntegral(BigDecimal d) {
        return d.stripTrailingZeros().scale() <= 0;
    }

    private static String typeName(JsonElement type) {
        return type.isJsonArray() ? type.toString() : type.getAsString();
    }

    /** JSON equality where 1 and 1.0 are equal (as in JSON Schema). */
    static boolean jsonEquals(JsonElement a, JsonElement b) {
        if (a.isJsonPrimitive() && b.isJsonPrimitive()) {
            JsonPrimitive pa = a.getAsJsonPrimitive();
            JsonPrimitive pb = b.getAsJsonPrimitive();
            if (pa.isNumber() && pb.isNumber()) {
                return pa.getAsBigDecimal().compareTo(pb.getAsBigDecimal()) == 0;
            }
            return pa.equals(pb);
        }
        if (a.isJsonArray() && b.isJsonArray()) {
            JsonArray aa = a.getAsJsonArray();
            JsonArray ab = b.getAsJsonArray();
            if (aa.size() != ab.size()) {
                return false;
            }
            for (int i = 0; i < aa.size(); i++) {
                if (!jsonEquals(aa.get(i), ab.get(i))) {
                    return false;
                }
            }
            return true;
        }
        if (a.isJsonObject() && b.isJsonObject()) {
            JsonObject oa = a.getAsJsonObject();
            JsonObject ob = b.getAsJsonObject();
            if (oa.size() != ob.size()) {
                return false;
            }
            for (Map.Entry<String, JsonElement> e : oa.entrySet()) {
                if (!ob.has(e.getKey()) || !jsonEquals(e.getValue(), ob.get(e.getKey()))) {
                    return false;
                }
            }
            return true;
        }
        return a.isJsonNull() && b.isJsonNull();
    }

    private static String escape(String token) {
        return token.replace("~", "~0").replace("/", "~1");
    }

    /** Collects the set of keywords used anywhere in a schema; the lint test uses it to assert the subset. */
    public static Set<String> keywordsUsed(JsonElement schema) {
        Set<String> out = new HashSet<>();
        collectKeywords(schema, out, false);
        return out;
    }

    private static void collectKeywords(JsonElement node, Set<String> out, boolean insideProperties) {
        if (node.isJsonArray()) {
            for (JsonElement item : node.getAsJsonArray()) {
                collectKeywords(item, out, false);
            }
        } else if (node.isJsonObject()) {
            for (Map.Entry<String, JsonElement> e : node.getAsJsonObject().entrySet()) {
                if (!insideProperties) {
                    out.add(e.getKey());
                }
                boolean mapOfSchemas = !insideProperties
                        && (e.getKey().equals("properties") || e.getKey().equals("patternProperties") || e.getKey().equals("$defs"));
                collectKeywords(e.getValue(), out, mapOfSchemas);
            }
        }
    }
}
