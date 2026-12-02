package dev.uiforge.plugin.hud;

import dev.uiforge.core.diff.CarrierDiff;
import dev.uiforge.core.glyph.GlyphText;
import dev.uiforge.plugin.render.AdventureSpans;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.title.Title;
import net.kyori.adventure.title.TitlePart;
import org.bukkit.entity.Player;

/**
 * What one player currently sees on each carrier, and the Adventure objects that put it there. Applies
 * {@link CarrierDiff} results: only changed slots cost a packet. The action bar is re-sent every 40 ticks because
 * the client fades it after 60; titles use a one-day stay time and are cleared explicitly.
 */
public final class PlayerHud {

    private static final int ACTION_BAR_RESEND_TICKS = 40;
    private static final Title.Times STICKY = Title.Times.times(Duration.ZERO, Duration.ofDays(1), Duration.ZERO);

    private final Player player;
    private final CarrierOwnership ownership;
    private final Map<CarrierSlot, GlyphText> shown = new TreeMap<>();
    private final Map<Integer, BossBar> bossBars = new HashMap<>();
    private long lastActionBarSend = Long.MIN_VALUE;
    private boolean titleShown;

    public PlayerHud(Player player, CarrierOwnership ownership) {
        this.player = player;
        this.ownership = ownership;
    }

    public Map<CarrierSlot, GlyphText> shown() {
        return shown;
    }

    /** Applies the new desired state. {@code bossBarCount} is how many boss bar slots must exist (ordering). */
    public void apply(Map<CarrierSlot, GlyphText> desired, long tick) {
        for (CarrierDiff.Change<CarrierSlot> change : CarrierDiff.diff(shown, desired)) {
            CarrierSlot slot = change.slot();
            switch (change) {
                case CarrierDiff.Change.Set<CarrierSlot> set -> {
                    Component component = AdventureSpans.toComponent(set.text());
                    switch (slot.carrier()) {
                        case BOSSBAR -> bossBar(slot.index()).name(component);
                        case ACTION_BAR -> {
                            ownership.expectActionBar(player.getUniqueId());
                            player.sendActionBar(component);
                            lastActionBarSend = tick;
                        }
                        case TITLE -> {
                            player.sendTitlePart(TitlePart.TIMES, STICKY);
                            ownership.expectTitle(player.getUniqueId());
                            player.sendTitlePart(TitlePart.TITLE, component);
                            titleShown = true;
                        }
                        case SUBTITLE -> {
                            player.sendTitlePart(TitlePart.TIMES, STICKY);
                            ownership.expectTitle(player.getUniqueId());
                            player.sendTitlePart(TitlePart.SUBTITLE, component);
                            titleShown = true;
                        }
                        case AUTO -> throw new IllegalStateException("AUTO slot");
                    }
                    shown.put(slot, set.text());
                }
                case CarrierDiff.Change.Clear<CarrierSlot> clear -> {
                    switch (slot.carrier()) {
                        case BOSSBAR -> {
                            BossBar bar = bossBars.remove(slot.index());
                            if (bar != null) {
                                player.hideBossBar(bar);
                            }
                        }
                        case ACTION_BAR -> {
                            ownership.expectActionBar(player.getUniqueId());
                            player.sendActionBar(Component.empty());
                        }
                        case TITLE, SUBTITLE -> {
                            if (titleShown && !desired.containsKey(CarrierSlot.TITLE) && !desired.containsKey(CarrierSlot.SUBTITLE)) {
                                player.clearTitle();
                                titleShown = false;
                            } else {
                                ownership.expectTitle(player.getUniqueId());
                                player.sendTitlePart(slot.carrier() == dev.uiforge.core.model.Carrier.TITLE ? TitlePart.TITLE : TitlePart.SUBTITLE,
                                        Component.empty());
                            }
                        }
                        case AUTO -> throw new IllegalStateException("AUTO slot");
                    }
                    shown.remove(slot);
                }
            }
        }
        GlyphText actionBar = shown.get(CarrierSlot.ACTION_BAR);
        if (actionBar != null && tick - lastActionBarSend >= ACTION_BAR_RESEND_TICKS) {
            ownership.expectActionBar(player.getUniqueId());
            player.sendActionBar(AdventureSpans.toComponent(actionBar));
            lastActionBarSend = tick;
        }
        // Boss bars must exist in slot order so that the client stacks them where the layout expects.
        Set<Integer> wanted = new java.util.TreeSet<>();
        for (CarrierSlot s : shown.keySet()) {
            if (s.carrier() == dev.uiforge.core.model.Carrier.BOSSBAR) {
                wanted.add(s.index());
            }
        }
        if (!wanted.isEmpty()) {
            int max = wanted.stream().mapToInt(Integer::intValue).max().orElse(0);
            for (int i = 0; i <= max; i++) {
                if (!bossBars.containsKey(i)) {
                    bossBar(i); // filler bar with an empty name keeps the stacking order
                }
            }
        }
    }

    private BossBar bossBar(int index) {
        // Bars are created in index order: an index above the current count forces the lower ones first.
        for (int i = 0; i < index; i++) {
            if (!bossBars.containsKey(i)) {
                createBar(i);
            }
        }
        BossBar bar = bossBars.get(index);
        return bar != null ? bar : createBar(index);
    }

    private BossBar createBar(int index) {
        BossBar bar = BossBar.bossBar(Component.empty(), 0f, BossBar.Color.WHITE, BossBar.Overlay.PROGRESS);
        bossBars.put(index, bar);
        ownership.expectBossBarAdd(player.getUniqueId());
        player.showBossBar(bar);
        return bar;
    }

    /** Removes everything we show (session end, pack lost, plugin disable). */
    public void clear() {
        for (BossBar bar : bossBars.values()) {
            player.hideBossBar(bar);
        }
        bossBars.clear();
        if (shown.containsKey(CarrierSlot.ACTION_BAR)) {
            ownership.expectActionBar(player.getUniqueId());
            player.sendActionBar(Component.empty());
        }
        if (titleShown) {
            player.clearTitle();
            titleShown = false;
        }
        shown.clear();
    }
}
