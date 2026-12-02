package dev.uiforge.plugin.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import dev.uiforge.core.layout.Viewport;
import dev.uiforge.core.schema.ProjectLayout;
import dev.uiforge.core.schema.UiForgeSchema;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class ActionSyntaxAndLocksTest {

    @Test
    void actionSyntaxRoundTripsAndValidates() {
        String line = "sound:minecraft:ui.button.click@1.4; command:warp lobby; open:shop; message:Bye {var:player_name}; console:say hi; close";
        JsonArray parsed = ActionSyntax.parse(line);
        assertEquals(6, parsed.size());
        assertEquals("run-as-console", parsed.get(4).getAsJsonObject().get("type").getAsString());
        assertEquals(1.4, parsed.get(0).getAsJsonObject().get("pitch").getAsDouble());
        for (var a : parsed) {
            assertTrue(UiForgeSchema.validator().validate(a, "#/$defs/action").isEmpty(), a.toString());
        }
        assertEquals(line, ActionSyntax.format(parsed));
        assertEquals(0, ActionSyntax.parse("  ").size());
        assertThrows(IllegalArgumentException.class, () -> ActionSyntax.parse("teleport:somewhere"));
    }

    @Test
    void locksExpireAndBelongToOneHolder() throws InterruptedException {
        EditLocks locks = new EditLocks();
        assertTrue(locks.tryAcquire(ProjectLayout.SCREEN, "a", "p1", "Piia", 10_000).isEmpty());
        Optional<EditLocks.Lock> other = locks.tryAcquire(ProjectLayout.SCREEN, "a", "web-1", "web", 10_000);
        assertEquals("Piia", other.orElseThrow().holderDisplay());
        assertTrue(locks.tryAcquire(ProjectLayout.SCREEN, "a", "p1", "Piia", 10_000).isEmpty(), "same holder refreshes");
        assertTrue(locks.tryAcquire(ProjectLayout.HUD, "a", "web-1", "web", 10_000).isEmpty(), "different kind, same id is another document");
        assertTrue(locks.refresh(ProjectLayout.SCREEN, "a", "p1", 10_000));
        assertFalse(locks.refresh(ProjectLayout.SCREEN, "a", "web-1", 10_000));
        locks.release(ProjectLayout.SCREEN, "a", "web-1");
        assertTrue(locks.holder(ProjectLayout.SCREEN, "a").isPresent(), "wrong holder cannot release");
        locks.release(ProjectLayout.SCREEN, "a", "p1");
        assertTrue(locks.holder(ProjectLayout.SCREEN, "a").isEmpty());
        assertTrue(locks.tryAcquire(ProjectLayout.SCREEN, "b", "p1", "Piia", 1).isEmpty());
        Thread.sleep(5);
        assertTrue(locks.tryAcquire(ProjectLayout.SCREEN, "b", "web-1", "web", 10_000).isEmpty(), "expired lock is free");
        locks.releaseAll("web-1");
        assertTrue(locks.all().isEmpty());
    }

    @Test
    void overlayElementsAreMarkedAndLocked() {
        var elements = EditorOverlay.build(new Viewport(320, 180, true), Optional.empty(), false, true, 8, "status", true);
        assertTrue(elements.size() > 60, "rulers, ticks, grid lines, status");
        assertTrue(elements.stream().allMatch(e -> e.id().startsWith(EditorOverlay.PREFIX)));
        assertTrue(elements.stream().allMatch(e -> e.common().locked()), "overlay is never selectable");
        var noGrid = EditorOverlay.build(new Viewport(320, 180, true), Optional.empty(), false, false, 8, "s", false);
        assertTrue(noGrid.size() < elements.size());
    }
}
