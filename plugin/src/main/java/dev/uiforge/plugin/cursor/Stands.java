package dev.uiforge.plugin.cursor;

import org.bukkit.Location;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;

/** Invisible helper entities: the seat that freezes the body and the camera target for the pin strategy. */
final class Stands {

    private Stands() {
    }

    /** An invisible, weightless, unkillable marker stand at {@code location}. */
    static ArmorStand spawn(Location location, Player onlyVisibleTo, boolean marker) {
        ArmorStand stand = (ArmorStand) location.getWorld().spawnEntity(location, EntityType.ARMOR_STAND);
        stand.setInvisible(true);
        stand.setMarker(marker);
        stand.setSmall(true);
        stand.setBasePlate(false);
        stand.setGravity(false);
        stand.setInvulnerable(true);
        stand.setSilent(true);
        stand.setPersistent(false);
        stand.setCanMove(false);
        stand.setCanTick(false);
        stand.setCollidable(false);
        stand.setVisibleByDefault(false);
        stand.customName(net.kyori.adventure.text.Component.text("uiforge-cursor"));
        stand.setCustomNameVisible(false);
        if (onlyVisibleTo != null) {
            onlyVisibleTo.showEntity(org.bukkit.plugin.java.JavaPlugin.getProvidingPlugin(Stands.class), stand);
        }
        return stand;
    }
}
