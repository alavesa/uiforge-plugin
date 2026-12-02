package dev.uiforge.plugin.hud;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.uiforge.core.model.Anchor;
import dev.uiforge.core.model.Carrier;
import dev.uiforge.core.model.Common;
import dev.uiforge.core.model.Element;
import dev.uiforge.core.model.TextStyle;
import java.util.List;
import java.util.function.Predicate;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;

class CarrierResolutionTest {

    private static HudLayer layer(Carrier carrier, boolean exclusive, Anchor... anchors) {
        List<Element> elements = java.util.Arrays.stream(anchors)
                .map(a -> (Element) new Element.Text(Common.at("t" + a.ordinal() + Math.random(), a, 0, 0), TextStyle.plain("x"))).toList();
        return new HudLayer() {
            public String id() { return "l"; }
            public Carrier carrier() { return carrier; }
            public int priority() { return 1; }
            public int refreshTicks() { return 1; }
            public List<Element> elements(dev.uiforge.core.layout.Viewport vp) { return elements; }
            public String source() { return "test"; }
            public boolean visibleTo(Player p, Predicate<String> t) { return true; }
            public boolean exclusive() { return exclusive; }
            public long startTick(Player p) { return 0; }
        };
    }

    @Test
    void autoFollowsDominantAnchor() {
        assertEquals(Carrier.BOSSBAR, HudManager.resolveCarrier(layer(Carrier.AUTO, false, Anchor.TOP_CENTER, Anchor.TOP_LEFT, Anchor.CENTER)));
        assertEquals(Carrier.ACTION_BAR, HudManager.resolveCarrier(layer(Carrier.AUTO, false, Anchor.BOTTOM_CENTER, Anchor.BOTTOM_RIGHT, Anchor.CENTER)));
        assertEquals(Carrier.TITLE, HudManager.resolveCarrier(layer(Carrier.AUTO, false, Anchor.CENTER, Anchor.CENTER_LEFT)));
        assertEquals(Carrier.BOSSBAR, HudManager.resolveCarrier(layer(Carrier.AUTO, false)), "ties and empty layers go to the boss bar");
    }

    @Test
    void screensDefaultToBossBarAndExplicitCarriersWin() {
        assertEquals(Carrier.BOSSBAR, HudManager.resolveCarrier(layer(Carrier.AUTO, true, Anchor.CENTER, Anchor.CENTER)));
        assertEquals(Carrier.SUBTITLE, HudManager.resolveCarrier(layer(Carrier.SUBTITLE, false, Anchor.TOP_CENTER)));
    }

    @Test
    void slotsOrderBossBarsFirstThenByIndex() {
        List<CarrierSlot> slots = new java.util.ArrayList<>(List.of(CarrierSlot.TITLE, CarrierSlot.bossBar(2), CarrierSlot.ACTION_BAR,
                CarrierSlot.bossBar(0), CarrierSlot.SUBTITLE));
        java.util.Collections.sort(slots);
        assertEquals(List.of(CarrierSlot.bossBar(0), CarrierSlot.bossBar(2), CarrierSlot.ACTION_BAR, CarrierSlot.TITLE, CarrierSlot.SUBTITLE), slots);
        assertTrue(CarrierSlot.bossBar(1).toString().equals("BOSSBAR1"));
    }
}
