package dev.uiforge.plugin.cursor;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/**
 * The player's state before a cursor session, as the {@code session} document of their player file. Captured and
 * written to disk BEFORE anything is changed; restored on every exit path and on the next join after a crash.
 */
public final class SessionSnapshot {

    private SessionSnapshot() {
    }

    public static JsonObject capture(Player player, CursorSettings.Mode mode) {
        JsonObject o = new JsonObject();
        o.addProperty("entered-at", Instant.now().toString());
        o.addProperty("mode", mode.name());
        o.addProperty("gamemode", player.getGameMode().name());
        Location l = player.getLocation();
        o.addProperty("world", l.getWorld().getName());
        o.addProperty("x", l.getX());
        o.addProperty("y", l.getY());
        o.addProperty("z", l.getZ());
        o.addProperty("yaw", l.getYaw());
        o.addProperty("pitch", l.getPitch());
        Entity vehicle = player.getVehicle();
        if (vehicle != null) {
            o.addProperty("vehicle", vehicle.getUniqueId().toString());
        }
        o.addProperty("held-slot", player.getInventory().getHeldItemSlot());
        JsonArray hotbar = new JsonArray();
        for (int i = 0; i < 9; i++) {
            ItemStack item = player.getInventory().getItem(i);
            hotbar.add(item == null || item.isEmpty() ? "" : Base64.getEncoder().encodeToString(item.serializeAsBytes()));
        }
        o.add("hotbar", hotbar);
        o.addProperty("allow-flight", player.getAllowFlight());
        o.addProperty("flying", player.isFlying());
        o.addProperty("walk-speed", player.getWalkSpeed());
        o.addProperty("fly-speed", player.getFlySpeed());
        o.addProperty("invulnerable", player.isInvulnerable());
        o.addProperty("collidable", player.isCollidable());
        o.addProperty("gravity", player.hasGravity());
        return o;
    }

    /** Records the helper entities so a crash recovery can remove them. */
    public static void recordStands(JsonObject snapshot, Optional<UUID> vehicleStand, Optional<UUID> cameraStand) {
        vehicleStand.ifPresent(id -> snapshot.addProperty("vehicle-stand", id.toString()));
        cameraStand.ifPresent(id -> snapshot.addProperty("camera-stand", id.toString()));
    }

    /**
     * Puts the player back. Tolerant: every field is optional in practice, a missing world falls back to the current
     * one, missing stands are ignored. Hidden cursor items are removed wherever they ended up.
     */
    public static void restore(Player player, JsonObject o, String hiddenItemModel) {
        if (player.getVehicle() != null) {
            player.leaveVehicle();
        }
        for (String key : new String[] {"vehicle-stand", "camera-stand"}) {
            if (o.has(key)) {
                try {
                    Entity e = Bukkit.getEntity(UUID.fromString(o.get(key).getAsString()));
                    if (e != null) {
                        e.remove();
                    }
                } catch (IllegalArgumentException ignored) {
                    // malformed id: nothing to remove
                }
            }
        }
        if (o.has("hotbar")) {
            JsonArray hotbar = o.getAsJsonArray("hotbar");
            for (int i = 0; i < Math.min(9, hotbar.size()); i++) {
                String b64 = hotbar.get(i).getAsString();
                ItemStack restored = b64.isEmpty() ? null : safeDeserialize(b64);
                player.getInventory().setItem(i, restored);
            }
        }
        // Any hidden item that escaped the hotbar (inventory moves are blocked, but be thorough).
        ItemStack[] contents = player.getInventory().getContents();
        for (int i = 0; i < contents.length; i++) {
            if (HiddenItem.isHidden(contents[i], hiddenItemModel)) {
                player.getInventory().setItem(i, null);
            }
        }
        if (o.has("held-slot")) {
            player.getInventory().setHeldItemSlot(Math.max(0, Math.min(8, o.get("held-slot").getAsInt())));
        }
        if (o.has("gamemode")) {
            try {
                player.setGameMode(GameMode.valueOf(o.get("gamemode").getAsString()));
            } catch (IllegalArgumentException ignored) {
                // unknown mode name: leave as is
            }
        }
        if (o.has("allow-flight")) {
            player.setAllowFlight(o.get("allow-flight").getAsBoolean());
        }
        if (o.has("flying") && player.getAllowFlight()) {
            player.setFlying(o.get("flying").getAsBoolean());
        }
        if (o.has("walk-speed")) {
            player.setWalkSpeed(clampSpeed(o.get("walk-speed")));
        }
        if (o.has("fly-speed")) {
            player.setFlySpeed(clampSpeed(o.get("fly-speed")));
        }
        if (o.has("invulnerable")) {
            player.setInvulnerable(o.get("invulnerable").getAsBoolean());
        }
        if (o.has("collidable")) {
            player.setCollidable(o.get("collidable").getAsBoolean());
        }
        if (o.has("gravity")) {
            player.setGravity(o.get("gravity").getAsBoolean());
        }
        if (o.has("vehicle")) {
            try {
                Entity vehicle = Bukkit.getEntity(UUID.fromString(o.get("vehicle").getAsString()));
                if (vehicle != null && vehicle.isValid()) {
                    vehicle.addPassenger(player);
                }
            } catch (IllegalArgumentException ignored) {
                // gone
            }
        }
        player.updateInventory();
    }

    /** Location recorded in the snapshot, if its world still exists. */
    public static Optional<Location> location(JsonObject o) {
        if (!o.has("world")) {
            return Optional.empty();
        }
        World world = Bukkit.getWorld(o.get("world").getAsString());
        if (world == null) {
            return Optional.empty();
        }
        return Optional.of(new Location(world, o.get("x").getAsDouble(), o.get("y").getAsDouble(), o.get("z").getAsDouble(),
                o.get("yaw").getAsFloat(), o.get("pitch").getAsFloat()));
    }

    private static float clampSpeed(JsonElement e) {
        return (float) Math.max(-1.0, Math.min(1.0, e.getAsDouble()));
    }

    private static ItemStack safeDeserialize(String b64) {
        try {
            return ItemStack.deserializeBytes(Base64.getDecoder().decode(b64));
        } catch (RuntimeException e) {
            return null;
        }
    }
}
