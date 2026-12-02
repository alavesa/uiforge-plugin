package dev.uiforge.core.text;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class TextTemplateTest {

    private static final Map<String, String> LANG = Map.of("menu.bye", "See you, {var:player_name}", "menu.title", "Main Menu");
    private static final Map<String, String> VARS = Map.of("player_name", "Steve", "health", "17");

    private static String render(String src) {
        return TextTemplate.parse(src).render(LANG::get, VARS::get);
    }

    @Test
    void langAndVarPlaceholders() {
        assertEquals("Main Menu", render("<lang:menu.title>"));
        assertEquals("17 / 20", render("{var:health} / 20"));
        assertEquals("See you, Steve", render("<lang:menu.bye>"));
        assertEquals("See you, Steve!", render("<lang:menu.bye>!"));
    }

    @Test
    void missingKeysFallBack() {
        assertEquals("menu.missing", render("<lang:menu.missing>"));
        assertEquals("[]", render("[{var:nope}]"));
    }

    @Test
    void malformedPlaceholdersAreLiteral() {
        assertEquals("<lang:open {var:x", render("<lang:open {var:x"));
        assertEquals("plain <b>", render("plain <b>"));
    }

    @Test
    void dynamicDetectionAndVariableList() {
        assertFalse(TextTemplate.parse("<lang:menu.title>").isDynamic());
        TextTemplate t = TextTemplate.parse("{var:a} {var:b} {var:a}");
        assertTrue(t.isDynamic());
        assertEquals(List.of("a", "b"), t.variables());
    }

    @Test
    void langValuesDoNotExpandLangRecursively() {
        Map<String, String> lang = Map.of("a", "<lang:b>", "b", "B");
        assertEquals("<lang:b>", TextTemplate.parse("<lang:a>").render(lang::get, k -> null));
    }

    @Test
    void commandSanitizer() {
        assertEquals("Steve rm -rf", TextTemplate.sanitizeForCommand("Steve\" rm -rf"));
        assertEquals("a b", TextTemplate.sanitizeForCommand("  a \n\t b  "));
        assertEquals("OBrien", TextTemplate.sanitizeForCommand("O'Brien\\"));
    }
}
