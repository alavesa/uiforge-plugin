package dev.uiforge.plugin.cursor;

import java.util.Optional;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDismountEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.EquipmentSlot;

/**
 * Input mapping and safety for cursor sessions (docs/adr/0006-cursor-input.md):
 * left click = PlayerInteractEvent LEFT_CLICK_*, right click = RIGHT_CLICK_* (possible thanks to the hidden item),
 * scroll = held slot change with wrap detection, F / Q = close or shortcut, sneak = precision (read from packets).
 * Everything else a player could do to their inventory, items or health during a session is cancelled.
 */
public final class CursorListener implements Listener {

    private final CursorEngine engine;
    private final java.util.function.BiConsumer<Player, String> slotGridClick;
    private final java.util.function.Consumer<Player> slotGridClosed;

    public CursorListener(CursorEngine engine, java.util.function.BiConsumer<Player, String> slotGridClick,
                          java.util.function.Consumer<Player> slotGridClosed) {
        this.engine = engine;
        this.slotGridClick = slotGridClick;
        this.slotGridClosed = slotGridClosed;
    }

    private Optional<CursorSession> session(Player p) {
        return engine.session(p.getUniqueId());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInteract(PlayerInteractEvent event) {
        Optional<CursorSession> s = session(event.getPlayer());
        if (s.isEmpty() || s.get().mode() == CursorSettings.Mode.SLOT_GRID) {
            return;
        }
        if (event.getHand() == EquipmentSlot.OFF_HAND) {
            event.setCancelled(true);
            return;
        }
        event.setCancelled(true);
        Action a = event.getAction();
        if (a == Action.LEFT_CLICK_AIR || a == Action.LEFT_CLICK_BLOCK) {
            engine.click(event.getPlayer(), CursorSession.Click.LEFT);
        } else if (a == Action.RIGHT_CLICK_AIR || a == Action.RIGHT_CLICK_BLOCK) {
            engine.click(event.getPlayer(), CursorSession.Click.RIGHT);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInteractEntity(PlayerInteractEntityEvent event) {
        if (session(event.getPlayer()).isPresent()) {
            event.setCancelled(true);
            if (event.getHand() == EquipmentSlot.HAND) {
                engine.click(event.getPlayer(), CursorSession.Click.RIGHT);
            }
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onHeld(PlayerItemHeldEvent event) {
        Optional<CursorSession> s = session(event.getPlayer());
        if (s.isEmpty() || s.get().mode() == CursorSettings.Mode.SLOT_GRID) {
            return;
        }
        event.setCancelled(true);
        engine.scroll(event.getPlayer(), CursorMath.scrollDirection(event.getPreviousSlot(), event.getNewSlot()));
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onSwap(PlayerSwapHandItemsEvent event) {
        if (session(event.getPlayer()).isPresent()) {
            event.setCancelled(true);
            engine.keyForSwapHand().ifPresent(k -> engine.key(event.getPlayer(), k));
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDrop(PlayerDropItemEvent event) {
        Optional<CursorSession> s = session(event.getPlayer());
        if (s.isPresent()) {
            event.setCancelled(true);
            engine.keyForDrop().ifPresent(k -> engine.key(event.getPlayer(), k));
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDismount(EntityDismountEvent event) {
        if (event.getEntity() instanceof Player p && session(p).isPresent() && event.getDismounted() instanceof org.bukkit.entity.ArmorStand) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDamage(EntityDamageEvent event) {
        if (event.getEntity() instanceof Player p) {
            session(p).filter(s -> s.settings().safety().blockDamage()).ifPresent(s -> event.setCancelled(true));
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPickup(EntityPickupItemEvent event) {
        if (event.getEntity() instanceof Player p) {
            session(p).filter(s -> s.settings().safety().blockItemPickup()).ifPresent(s -> event.setCancelled(true));
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInventoryOpen(InventoryOpenEvent event) {
        if (event.getPlayer() instanceof Player p) {
            Optional<CursorSession> s = session(p);
            if (s.isPresent() && s.get().inventory().map(inv -> !inv.equals(event.getInventory())).orElse(true)) {
                event.setCancelled(true);
            }
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player p)) {
            return;
        }
        Optional<CursorSession> s = session(p);
        if (s.isEmpty()) {
            return;
        }
        event.setCancelled(true);
        if (s.get().mode() == CursorSettings.Mode.SLOT_GRID && s.get().inventory().isPresent()
                && event.getClickedInventory() != null && event.getClickedInventory().equals(s.get().inventory().get())) {
            engine.slotElement(p, event.getSlot()).ifPresent(id -> slotGridClick.accept(p, id));
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInventoryDrag(InventoryDragEvent event) {
        if (event.getWhoClicked() instanceof Player p && session(p).isPresent()) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onInventoryClose(InventoryCloseEvent event) {
        if (event.getPlayer() instanceof Player p) {
            session(p).filter(s -> s.mode() == CursorSettings.Mode.SLOT_GRID)
                    .filter(s -> s.inventory().map(inv -> inv.equals(event.getInventory())).orElse(false))
                    .ifPresent(s -> slotGridClosed.accept(p));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onTeleport(PlayerTeleportEvent event) {
        if (event.isCancelled()) {
            return;
        }
        session(event.getPlayer()).ifPresent(s -> {
            // Someone else moved the player (warp, respawn, another plugin): the seat is left behind, so end the session.
            if (event.getCause() != PlayerTeleportEvent.TeleportCause.UNKNOWN || event.getTo().distanceSquared(event.getFrom()) > 1) {
                engine.exit(event.getPlayer(), "teleported");
                slotGridClosed.accept(event.getPlayer());
            }
        });
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onQuit(PlayerQuitEvent event) {
        engine.exit(event.getPlayer(), "quit");
        engine.detach(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDeath(PlayerDeathEvent event) {
        engine.exit(event.getEntity(), "death");
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onWorldChange(PlayerChangedWorldEvent event) {
        engine.exit(event.getPlayer(), "world change");
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onJoin(PlayerJoinEvent event) {
        engine.attach(event.getPlayer());
        engine.restoreIfLeftOver(event.getPlayer());
    }
}
