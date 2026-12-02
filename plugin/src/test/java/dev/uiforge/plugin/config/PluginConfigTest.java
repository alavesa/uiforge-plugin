package dev.uiforge.plugin.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.uiforge.core.io.YamlToJson;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class PluginConfigTest {

    @Test
    void defaultsMatchTheSchemaDefaults() {
        PluginConfig c = PluginConfig.defaults();
        assertEquals("en", c.locale());
        assertEquals("127.0.0.1", c.web().settings().bindAddress());
        assertEquals(8085, c.web().settings().port());
        assertFalse(c.web().settings().allowRemoteBind());
        assertEquals(4, c.hud().bossbarSlots());
        assertEquals(PluginConfig.ConflictStrategy.SHARE, c.hud().conflict());
        assertFalse(c.actions().allowRunAsConsole());
        assertEquals(427, c.calibration().defaultGuiWidth());
        assertEquals("http://127.0.0.1:8085", c.packBaseUrl());
        assertTrue(c.packPrompt().isEmpty());
    }

    @Test
    void parsesTheExampleConfig() throws IOException {
        Path file = Path.of(System.getProperty("uiforge.examples"), "config.yml");
        JsonObject doc = YamlToJson.parse(Files.readString(file)).getAsJsonObject();
        PluginConfig c = PluginConfig.from(doc);
        assertEquals(20, c.pack().rebuildDebounceTicks());
        assertEquals(300, c.web().tokenTtlSeconds());
        assertEquals(300, c.web().requestsPerMinute());
        assertEquals(10, c.editor().backups());
        assertEquals("<lang:pack.prompt>", c.packPrompt().orElseThrow());
    }

    @Test
    void packUrlPrefersExplicitPublicUrl() {
        JsonObject doc = JsonParser.parseString("{\"pack\":{\"public-url\":\"https://cdn.example.org/ui/\"},"
                + "\"web-server\":{\"public-url\":\"https://ui.example.org\"}}").getAsJsonObject();
        assertEquals("https://cdn.example.org/ui", PluginConfig.from(doc).packBaseUrl());
        JsonObject doc2 = JsonParser.parseString("{\"web-server\":{\"public-url\":\"https://ui.example.org\"}}").getAsJsonObject();
        assertEquals("https://ui.example.org", PluginConfig.from(doc2).packBaseUrl());
    }
}
