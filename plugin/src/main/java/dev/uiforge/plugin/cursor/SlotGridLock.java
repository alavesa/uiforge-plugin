package dev.uiforge.plugin.cursor;

import dev.uiforge.core.layout.Placed;
import dev.uiforge.core.layout.Viewport;
import dev.uiforge.core.model.Element;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

/**
 * Strategy C. No camera trick at all: the screen's interactive elements are projected onto a chest inventory
 * (9 columns x N rows) by their position, and inventory clicks become element clicks. Coarse, but works for every
 * client including Bedrock through Geyser, and needs no server internals.
 */
public final class SlotGridLock implements CameraLock {

    private final int rows;
    private final String title;
    private final java.util.function.Function<Player, String> textRenderer;

    public SlotGridLock(int rows, String title, java.util.function.Function<Player, String> textRenderer) {
        this.rows = Math.max(1, Math.min(6, rows));
        this.title = title;
        this.textRenderer = textRenderer;
    }

    @Override
    public CursorSettings.Mode mode() {
        return CursorSettings.Mode.SLOT_GRID;
    }

    /** Maps interactive elements to slots by their centre; collisions take the nearest free slot. */
    public static Map<Integer, String> mapSlots(List<Placed> placed, Viewport viewport, int rows) {
        Map<Integer, String> out = new HashMap<>();
        for (Placed p : placed) {
            if (!p.interactive()) {
                continue;
            }
            int slot;
            if (p.element() instanceof Element.Slot s) {
                slot = Math.min(rows * 9 - 1, s.slot());
            } else {
                int cx = p.x() + p.width() / 2;
                int cy = p.y() + p.height() / 2;
                int col = Math.max(0, Math.min(8, cx * 9 / Math.max(1, viewport.width())));
                int row = Math.max(0, Math.min(rows - 1, cy * rows / Math.max(1, viewport.height())));
                slot = row * 9 + col;
            }
            int tries = 0;
            while (out.containsKey(slot) && tries < rows * 9) {
                slot = (slot + 1) % (rows * 9);
                tries++;
            }
            if (!out.containsKey(slot)) {
                out.put(slot, p.element().id());
            }
        }
        return out;
    }

    @Override
    public void engage(CursorSession session) {
        Player player = session.player();
        List<Placed> placed = session.layoutSupplier().get();
        Map<Integer, String> slots = mapSlots(placed, session.viewport(), rows);
        Inventory inventory = Bukkit.createInventory(null, rows * 9, Component.text(textRenderer.apply(player)));
        for (Map.Entry<Integer, String> e : slots.entrySet()) {
            Optional<Placed> p = placed.stream().filter(pl -> pl.element().id().equals(e.getValue())).findFirst();
            if (p.isEmpty()) {
                continue;
            }
            inventory.setItem(e.getKey(), itemFor(p.get().element(), player, session));
        }
        session.setSlotMap(slots);
        session.setInventory(Optional.of(inventory));
        player.openInventory(inventory);
    }

    private ItemStack itemFor(Element element, Player player, CursorSession session) {
        if (element instanceof Element.Slot s && s.item().isPresent()) {
            Element.SlotItem si = s.item().get();
            Material m;
            try {
                m = Material.valueOf(si.material());
            } catch (IllegalArgumentException e) {
                m = Material.PAPER;
            }
            ItemStack item = ItemStack.of(m, si.amount());
            si.name().ifPresent(n -> item.setData(io.papermc.paper.datacomponent.DataComponentTypes.ITEM_NAME,
                    Component.text(session.renderText(n))));
            return item;
        }
        ItemStack item = ItemStack.of(Material.PAPER);
        String label = element instanceof Element.Button b && b.label().isPresent() ? session.renderText(b.label().get().text()) : element.id();
        item.setData(io.papermc.paper.datacomponent.DataComponentTypes.ITEM_NAME, Component.text(label));
        return item;
    }

    @Override
    public void tick(CursorSession session) {
    }

    @Override
    public void disengage(CursorSession session) {
        Player player = session.player();
        session.inventory().ifPresent(inv -> {
            if (player.getOpenInventory().getTopInventory().equals(inv)) {
                player.closeInventory();
            }
        });
        session.setInventory(Optional.empty());
    }

    @Override
    public boolean swallowsRotation() {
        return false;
    }
}
