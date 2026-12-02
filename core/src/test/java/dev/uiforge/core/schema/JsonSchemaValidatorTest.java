package dev.uiforge.core.schema;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.List;
import org.junit.jupiter.api.Test;

class JsonSchemaValidatorTest {

    private static JsonSchemaValidator v(String schema) {
        return new JsonSchemaValidator(JsonParser.parseString(schema).getAsJsonObject());
    }

    private static JsonElement j(String json) {
        return JsonParser.parseString(json);
    }

    @Test
    void typesIncludingIntegerVersusNumber() {
        JsonSchemaValidator s = v("{\"type\":\"integer\"}");
        assertTrue(s.validate(j("3")).isEmpty());
        assertTrue(s.validate(j("3.0")).isEmpty());
        assertEquals(1, s.validate(j("3.5")).size());
        assertEquals(1, s.validate(j("\"3\"")).size());
        assertTrue(v("{\"type\":[\"string\",\"null\"]}").validate(j("null")).isEmpty());
    }

    @Test
    void numericBounds() {
        JsonSchemaValidator s = v("{\"type\":\"number\",\"minimum\":0,\"exclusiveMaximum\":10,\"multipleOf\":0.5}");
        assertTrue(s.validate(j("9.5")).isEmpty());
        assertEquals("must be < 10", s.validate(j("10")).get(0).message());
        assertEquals("must be >= 0", s.validate(j("-1")).get(0).message());
        assertEquals("must be multiple of 0.5", s.validate(j("0.3")).get(0).message());
    }

    @Test
    void stringsCountCodePoints() {
        JsonSchemaValidator s = v("{\"type\":\"string\",\"minLength\":2,\"maxLength\":2,\"pattern\":\"^[^a]*$\"}");
        assertTrue(s.validate(j("\"\\uD83D\\uDE00\\uD83D\\uDE00\"")).isEmpty(), "two emoji = two code points");
        assertEquals(2, s.validate(j("\"abc\"")).size(), "too long and contains 'a'");
        assertEquals(1, s.validate(j("\"b\"")).size(), "too short");
        assertTrue(s.validate(j("\"bb\"")).isEmpty());
    }

    @Test
    void objectsRequiredAdditionalAndPropertyNames() {
        JsonSchemaValidator s = v("{\"type\":\"object\",\"required\":[\"a\"],\"properties\":{\"a\":{\"type\":\"integer\"}},"
                + "\"additionalProperties\":false,\"propertyNames\":{\"pattern\":\"^[a-z]+$\"}}");
        assertTrue(s.validate(j("{\"a\":1}")).isEmpty());
        List<ValidationError> errors = s.validate(j("{\"B\":1}"));
        assertTrue(errors.stream().anyMatch(e -> e.message().contains("required property 'a'")));
        assertTrue(errors.stream().anyMatch(e -> e.message().contains("additional properties")));
        assertTrue(errors.stream().anyMatch(e -> e.message().contains("property name 'B'")));
        assertEquals("/a", s.validate(j("{\"a\":\"x\"}")).get(0).instancePath());
    }

    @Test
    void patternPropertiesAndSchemaValuedAdditional() {
        JsonSchemaValidator s = v("{\"type\":\"object\",\"patternProperties\":{\"^n_\":{\"type\":\"number\"}},"
                + "\"additionalProperties\":{\"type\":\"string\"}}");
        assertTrue(s.validate(j("{\"n_1\":1,\"other\":\"x\"}")).isEmpty());
        assertEquals(1, s.validate(j("{\"n_1\":\"no\"}")).size());
        assertEquals(1, s.validate(j("{\"other\":1}")).size());
    }

    @Test
    void arraysItemsPrefixUnique() {
        JsonSchemaValidator s = v("{\"type\":\"array\",\"prefixItems\":[{\"type\":\"string\"}],\"items\":{\"type\":\"integer\"},"
                + "\"minItems\":1,\"maxItems\":3,\"uniqueItems\":true}");
        assertTrue(s.validate(j("[\"a\",1,2]")).isEmpty());
        assertEquals(1, s.validate(j("[\"a\",1,1]")).size());
        assertEquals(1, s.validate(j("[]")).size());
        assertEquals("/2", s.validate(j("[\"a\",1,\"b\"]")).get(0).instancePath());
    }

    @Test
    void combinators() {
        JsonSchemaValidator one = v("{\"oneOf\":[{\"type\":\"string\"},{\"type\":\"number\"},{\"type\":\"integer\"}]}");
        assertTrue(one.validate(j("\"s\"")).isEmpty());
        assertTrue(one.validate(j("1")).get(0).message().contains("matched 2"));
        JsonSchemaValidator any = v("{\"anyOf\":[{\"type\":\"string\"},{\"type\":\"number\"}]}");
        assertTrue(any.validate(j("1")).isEmpty());
        assertEquals("must match a schema in anyOf", any.validate(j("true")).get(0).message());
        JsonSchemaValidator all = v("{\"allOf\":[{\"type\":\"integer\"},{\"minimum\":5}]}");
        assertEquals(1, all.validate(j("3")).size());
        JsonSchemaValidator not = v("{\"not\":{\"const\":\"x\"}}");
        assertEquals(1, not.validate(j("\"x\"")).size());
        JsonSchemaValidator cond = v("{\"if\":{\"const\":1},\"then\":{\"type\":\"integer\"},\"else\":{\"type\":\"string\"}}");
        assertTrue(cond.validate(j("1")).isEmpty());
        assertTrue(cond.validate(j("\"a\"")).isEmpty());
        assertEquals(1, cond.validate(j("2")).size());
    }

    @Test
    void enumAndConstUseJsonEquality() {
        JsonSchemaValidator s = v("{\"enum\":[1,\"a\",{\"k\":[1,2]}]}");
        assertTrue(s.validate(j("1.0")).isEmpty());
        assertTrue(s.validate(j("{\"k\":[1,2.0]}")).isEmpty());
        assertEquals(1, s.validate(j("2")).size());
    }

    @Test
    void refsAndDefs() {
        JsonSchemaValidator s = v("{\"$id\":\"https://x/s.json\",\"$defs\":{\"id\":{\"type\":\"string\",\"pattern\":\"^[a-z]+$\"}},"
                + "\"type\":\"object\",\"properties\":{\"a\":{\"$ref\":\"#/$defs/id\"},\"b\":{\"$ref\":\"https://x/s.json#/$defs/id\"}}}");
        assertTrue(s.validate(j("{\"a\":\"ok\",\"b\":\"ok\"}")).isEmpty());
        assertEquals("#/$defs/id/pattern", s.validate(j("{\"a\":\"NO\"}")).get(0).schemaPath());
        assertTrue(s.validate(j("\"ok\""), "#/$defs/id").isEmpty());
    }

    @Test
    void unsupportedKeywordsAndBadRefsFailConstruction() {
        assertThrows(SchemaException.class, () -> v("{\"unevaluatedProperties\":false}"));
        assertThrows(SchemaException.class, () -> v("{\"$ref\":\"#/$defs/missing\"}"));
        assertThrows(SchemaException.class, () -> v("{\"$ref\":\"https://other/schema.json#\"}"));
        assertThrows(SchemaException.class, () -> v("{\"pattern\":\"[\"}"));
    }

    @Test
    void annotationsAndExtensionsAreIgnored() {
        JsonObject schema = JsonParser.parseString("{\"title\":\"t\",\"description\":\"d\",\"default\":1,\"x-custom\":true,\"type\":\"integer\"}").getAsJsonObject();
        assertTrue(new JsonSchemaValidator(schema).validate(j("1")).isEmpty());
    }
}
