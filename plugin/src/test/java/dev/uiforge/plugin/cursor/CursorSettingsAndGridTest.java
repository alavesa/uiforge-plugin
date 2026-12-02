package dev.uiforge.plugin.cursor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import dev.uiforge.core.io.YamlToJson;
import dev.uiforge.core.layout.Placed;
import dev.uiforge.core.layout.Viewport;
import dev.uiforge.core.model.Actions;
import dev.uiforge.core.model.Anchor;
import dev.uiforge.core.model.Common;
import dev.uiforge.core.model.Element;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class CursorSettingsAndGridTest {

    @Test
    void parsesTheExampleCursorFile() throws IOException {
        JsonObject doc = YamlToJson.parse(Files.readString(Path.of(System.getProperty("uiforge.examples"), "cursor.yml"))).getAsJsonObject();
        CursorSettings s = CursorSettings.from(doc);
        assertEquals(CursorSettings.Mode.AUTO, s.mode());
        assertEquals("cursor", s.image().orElseThrow());
        assertEquals(4, s.sensitivity());
        assertEquals(0.25, s.precisionMultiplier());
        assertEquals(5, s.recenterDegrees());
        assertEquals(64, s.clampMargin());
        assertEquals(CursorSettings.Filter.ONE_EURO, s.smoothing().filter());
        assertEquals("uiforge:cursor_hand", s.hiddenItemModel());
        assertEquals(CursorSettings.Key.SWAP_HAND, s.closeKey());
        assertEquals(CursorSettings.Key.DROP, s.shortcutKey());
        assertEquals(600, s.safety().timeoutSeconds());
        assertEquals(6, s.slotGridRows());
        CursorSettings d = CursorSettings.defaults();
        assertEquals(CursorSettings.RendererKind.AUTO, d.renderer());
        assertTrue(d.image().isEmpty());
    }

    private static Placed button(String id, int x, int y) {
        Element.Button b = new Element.Button(Common.at(id, Anchor.TOP_LEFT, x, y), Optional.empty(), 40, 20, 1, 1, Optional.empty(),
                Optional.empty(), Map.of(), Optional.empty(), Optional.empty(), Actions.EMPTY);
        return new Placed(b, x, y, 40, 20, 0, true, true, 1, Optional.empty(), 0);
    }

    @Test
    void slotGridMapsByPositionAndResolvesCollisions() {
        Viewport vp = new Viewport(360, 180, true);
        List<Placed> placed = List.of(button("a", 0, 0), button("b", 10, 5), button("c", 320, 160),
                new Placed(new Element.Slot(Common.at("s", Anchor.TOP_LEFT, 0, 0), 13, Optional.empty(), Actions.EMPTY), 0, 0, 18, 18, 0,
                        true, true, 1, Optional.empty(), 0));
        Map<Integer, String> slots = SlotGridLock.mapSlots(placed, vp, 6);
        assertEquals("a", slots.get(0));
        assertEquals("b", slots.get(1), "collision moves to the next free slot");
        assertEquals("c", slots.get(5 * 9 + 8), "bottom-right lands in the last slot");
        assertEquals("s", slots.get(13), "slot elements keep their slot");
        Map<Integer, String> oneRow = SlotGridLock.mapSlots(placed, vp, 1);
        assertTrue(oneRow.values().containsAll(List.of("a", "b", "c", "s")), oneRow.toString());
        assertTrue(oneRow.keySet().stream().allMatch(k -> k < 9));
    }
}
