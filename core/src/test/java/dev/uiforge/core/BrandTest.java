package dev.uiforge.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class BrandTest {

    @Test
    void namespaceIsValidResourceLocationNamespace() {
        assertTrue(Brand.NAMESPACE.matches("[a-z0-9_.-]+"), Brand.NAMESPACE);
        assertEquals(Brand.NAMESPACE, Brand.ID);
    }

    @Test
    void keyBuildsNamespacedIds() {
        assertEquals(Brand.NAMESPACE + ":ui", Brand.key("ui"));
        assertEquals(Brand.NAMESPACE + ":editor/select", Brand.key("editor/select"));
        assertThrows(IllegalArgumentException.class, () -> Brand.key("Upper"));
        assertThrows(IllegalArgumentException.class, () -> Brand.key(""));
    }

    @Test
    void permissionUsesLowerCaseRoot() {
        assertEquals(Brand.ID + ".edit", Brand.permission("edit"));
    }

    @Test
    void schemaIsPublishedWithTheJar() {
        assertTrue(getClass().getResourceAsStream("/uiforge/schema/uiforge.schema.json") != null,
                "schema/uiforge.schema.json must be packaged into core resources");
    }
}
