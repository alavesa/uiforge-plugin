package dev.uiforge.core.schema;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.uiforge.core.io.YamlToJson;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

/**
 * The shared contract with the web editor: every vector in schema/test-vectors and every example file must get the
 * same verdict here as in Ajv (web-editor/tests). Vectors are packaged into test resources by the core build.
 */
class SchemaVectorsTest {

    private static final List<String> VECTORS = List.of(
            "action-run-as-console-needs-command-invalid.json",
            "cursor-valid.json",
            "glyphs-lock-valid.json",
            "hud-valid.json",
            "screen-bad-id-invalid.json",
            "screen-minimal-valid.json",
            "screen-unknown-element-key-invalid.json");

    @TestFactory
    Stream<DynamicTest> vectors() {
        JsonSchemaValidator validator = UiForgeSchema.validator();
        return VECTORS.stream().map(name -> DynamicTest.dynamicTest(name, () -> {
            JsonObject vector = readResource("/uiforge/schema/test-vectors/" + name);
            List<ValidationError> errors = validator.validate(vector.get("document"), vector.get("ref").getAsString());
            boolean expected = vector.get("valid").getAsBoolean();
            assertEquals(expected, errors.isEmpty(), name + ": " + errors);
        }));
    }

    @Test
    void vectorListMatchesDirectory() throws IOException {
        // Guards against adding a vector file without listing it here (the resource dir cannot be listed from a jar).
        Path dir = Path.of(System.getProperty("uiforge.schemaDir"), "test-vectors");
        List<String> onDisk = new ArrayList<>();
        try (Stream<Path> files = Files.list(dir)) {
            files.filter(p -> p.toString().endsWith(".json")).map(p -> p.getFileName().toString()).sorted().forEach(onDisk::add);
        }
        assertEquals(onDisk, VECTORS.stream().sorted().toList());
    }

    @TestFactory
    Stream<DynamicTest> exampleProject() throws IOException {
        Path project = Path.of(System.getProperty("uiforge.examples"));
        JsonSchemaValidator validator = UiForgeSchema.validator();
        List<Path> files;
        try (Stream<Path> walk = Files.walk(project)) {
            files = walk.filter(p -> p.toString().endsWith(".yml")).sorted().toList();
        }
        assertTrue(files.size() >= 8, "expected the example project files, found " + files.size());
        return files.stream().map(file -> DynamicTest.dynamicTest(project.relativize(file).toString(), () -> {
            String rel = project.relativize(file).toString().replace('\\', '/');
            ProjectLayout kind = ProjectLayout.of(rel).orElseThrow(() -> new AssertionError("no kind for " + rel));
            JsonElement doc = YamlToJson.parse(Files.readString(file, StandardCharsets.UTF_8));
            List<ValidationError> errors = validator.validate(doc, kind.ref());
            assertTrue(errors.isEmpty(), rel + ": " + errors);
            List<ValidationError> rootErrors = validator.validate(doc);
            assertTrue(rootErrors.isEmpty(), rel + " (root oneOf): " + rootErrors);
        }));
    }

    @Test
    void schemaStaysInsideTheSubset() {
        Set<String> used = JsonSchemaValidator.keywordsUsed(UiForgeSchema.schema());
        Set<String> allowed = Set.of("$schema", "$id", "title", "description", "x-uiforge-schema-version", "oneOf",
                "$defs", "type", "const", "pattern", "minimum", "maximum", "exclusiveMinimum", "exclusiveMaximum",
                "additionalProperties", "properties", "required", "$ref", "default", "enum", "minLength", "maxLength",
                "items", "maxItems", "minItems", "uniqueItems", "allOf", "anyOf", "propertyNames", "patternProperties",
                "prefixItems", "multipleOf", "not", "if", "then", "else");
        List<String> unexpected = used.stream().filter(k -> !allowed.contains(k)).sorted().toList();
        assertTrue(unexpected.isEmpty(), "keywords outside the documented subset: " + unexpected);
    }

    @Test
    void errorsCarryInstancePaths() {
        JsonElement doc = JsonParser.parseString(
                "{\"schema\":1,\"type\":\"screen\",\"id\":\"ok\",\"elements\":[{\"id\":\"a\",\"type\":\"text\",\"text\":\"x\",\"x\":99999}]}");
        List<ValidationError> errors = UiForgeSchema.validator().validate(doc, "#/$defs/screenFile");
        assertTrue(errors.stream().anyMatch(e -> e.instancePath().equals("/elements/0/x")), errors.toString());
    }

    @Test
    void schemaIdIsUsableAsRefPrefix() {
        JsonSchemaValidator validator = UiForgeSchema.validator();
        JsonElement doc = JsonParser.parseString("{\"type\":\"close\"}");
        assertTrue(validator.validate(doc, validator.id() + "#/$defs/action").isEmpty());
    }

    private static JsonObject readResource(String name) throws IOException {
        try (var in = SchemaVectorsTest.class.getResourceAsStream(name)) {
            if (in == null) {
                throw new IOException("missing resource " + name + " (" + URI.create("classpath:" + name) + ")");
            }
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }
}
