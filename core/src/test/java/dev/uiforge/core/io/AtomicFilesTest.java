package dev.uiforge.core.io;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AtomicFilesTest {

    @TempDir
    Path dir;

    @Test
    void writesReplaceAtomicallyAndLeaveNoTemp() throws IOException {
        Path f = dir.resolve("sub/screens/a.yml");
        AtomicFiles.writeString(f, "one");
        AtomicFiles.writeString(f, "two");
        assertEquals("two", Files.readString(f));
        assertFalse(Files.exists(dir.resolve("sub/screens/a.yml.tmp")));
    }

    @Test
    void backupRotationKeepsNewestFirst() throws IOException {
        Path f = dir.resolve("main_menu.yml");
        for (int i = 1; i <= 4; i++) {
            BackupRotation.rotate(f, 3);
            AtomicFiles.writeString(f, "v" + i);
        }
        Path backups = dir.resolve(".backups");
        assertEquals("v3", Files.readString(backups.resolve("main_menu.1.yml")));
        assertEquals("v2", Files.readString(backups.resolve("main_menu.2.yml")));
        assertEquals("v1", Files.readString(backups.resolve("main_menu.3.yml")));
        assertFalse(Files.exists(backups.resolve("main_menu.4.yml")));
        assertEquals("v4", Files.readString(f));
        BackupRotation.rotate(dir.resolve("missing.yml"), 3);
        assertFalse(Files.exists(dir.resolve("missing.yml")));
    }

    @Test
    void yamlDumpRoundTripsThroughTheParser() throws IOException {
        JsonObject doc = JsonParser.parseString("{\"schema\":1,\"next-codepoint\":57344,\"glyphs\":{\"a@8@7#0\":57344},"
                + "\"spaces\":{\"-1\":57345,\"0.25\":57346},\"list\":[1,2.5,\"x\",true,null],\"big\":12345678901}").getAsJsonObject();
        Path f = dir.resolve("lock.yml");
        YamlIo.write(f, doc, "GENERATED\nsecond line");
        String text = Files.readString(f);
        assertTrue(text.startsWith("# GENERATED\n# second line\n"), text);
        assertTrue(text.contains("'-1': 57345") || text.contains("\"-1\": 57345") || text.contains("-1: 57345"), text);
        assertEquals(doc, YamlIo.read(f));
    }
}
