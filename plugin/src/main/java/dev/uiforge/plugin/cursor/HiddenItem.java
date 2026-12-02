package dev.uiforge.plugin.cursor;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.TooltipDisplay;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;

/**
 * The item held during a cursor session so that right-click on air produces a packet. Its item model is the empty
 * model the pack generates, so nothing is drawn in the hand or the hotbar.
 */
public final class HiddenItem {

    private HiddenItem() {
    }

    @SuppressWarnings("PatternValidation")
    public static ItemStack create(String material, String itemModel) {
        Material m;
        try {
            m = Material.valueOf(material);
        } catch (IllegalArgumentException e) {
            m = Material.PAPER;
        }
        ItemStack item = ItemStack.of(m);
        item.setData(DataComponentTypes.ITEM_MODEL, Key.key(itemModel));
        item.setData(DataComponentTypes.ITEM_NAME, Component.empty());
        item.setData(DataComponentTypes.TOOLTIP_DISPLAY, TooltipDisplay.tooltipDisplay().hideTooltip(true).build());
        item.setData(DataComponentTypes.MAX_STACK_SIZE, 1);
        return item;
    }

    @SuppressWarnings("PatternValidation")
    public static boolean isHidden(ItemStack item, String itemModel) {
        if (item == null || item.isEmpty()) {
            return false;
        }
        Key model = item.getData(DataComponentTypes.ITEM_MODEL);
        return model != null && model.equals(Key.key(itemModel));
    }
}
