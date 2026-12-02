package dev.uiforge.plugin.pack;

import dev.uiforge.core.Brand;
import dev.uiforge.core.pack.BuiltPack;
import dev.uiforge.plugin.config.PluginConfig;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import java.util.logging.Logger;
import net.kyori.adventure.resource.ResourcePackInfo;
import net.kyori.adventure.resource.ResourcePackRequest;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerResourcePackStatusEvent;

/**
 * Sends the current pack to players under one stable UUID (so re-pushes replace, never stack) and tracks what each
 * player has (docs/adr/0011-pack-hosting.md). The runtime draws glyph UIs only for players in {@link State#LOADED}.
 */
public final class PackDelivery implements Listener {

    /** Stable id derived from the plugin name: the same across restarts and servers. */
    public static final UUID PACK_ID = UUID.nameUUIDFromBytes((Brand.NAMESPACE + ":pack").getBytes(StandardCharsets.UTF_8));

    public enum State { NONE, PENDING, LOADED, DECLINED, FAILED }

    public record PlayerPack(State state, String sha1) {
        static final PlayerPack NONE = new PlayerPack(State.NONE, "");
    }

    private final Logger log;
    private final PackService packs;
    private final Supplier<PluginConfig> config;
    private final Map<UUID, PlayerPack> states = new ConcurrentHashMap<>();
    private final Map<UUID, String> pendingSha = new ConcurrentHashMap<>();

    public PackDelivery(Logger log, PackService packs, Supplier<PluginConfig> config) {
        this.log = log;
        this.packs = packs;
        this.config = config;
        packs.onBuilt(this::pushToAll);
    }

    public PlayerPack state(UUID player) {
        return states.getOrDefault(player, PlayerPack.NONE);
    }

    /** True when the player has the current pack loaded. */
    public boolean isCurrent(Player player) {
        Optional<BuiltPack> current = packs.current();
        PlayerPack s = state(player.getUniqueId());
        return current.isPresent() && s.state() == State.LOADED && s.sha1().equals(current.get().sha1());
    }

    public String url(BuiltPack pack) {
        return config.get().packBaseUrl() + "/pack/" + pack.sha1() + ".zip";
    }

    public void send(Player player) {
        Optional<BuiltPack> current = packs.current();
        if (current.isEmpty()) {
            return;
        }
        BuiltPack pack = current.get();
        PlayerPack s = state(player.getUniqueId());
        if (s.state() == State.LOADED && s.sha1().equals(pack.sha1())) {
            return;
        }
        if (s.state() == State.PENDING && pack.sha1().equals(pendingSha.get(player.getUniqueId()))) {
            return;
        }
        PluginConfig cfg = config.get();
        ResourcePackInfo info = ResourcePackInfo.resourcePackInfo(PACK_ID, URI.create(url(pack)), pack.sha1());
        ResourcePackRequest.Builder request = ResourcePackRequest.resourcePackRequest()
                .packs(info)
                .replace(true)
                .required(cfg.pack().required());
        cfg.packPrompt().ifPresent(p -> request.prompt(Component.text(p)));
        states.put(player.getUniqueId(), new PlayerPack(State.PENDING, pack.sha1()));
        pendingSha.put(player.getUniqueId(), pack.sha1());
        player.sendResourcePacks(request.build());
    }

    private void pushToAll(BuiltPack pack) {
        for (Player p : Bukkit.getOnlinePlayers()) {
            send(p);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        states.remove(event.getPlayer().getUniqueId());
        send(event.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        states.remove(event.getPlayer().getUniqueId());
        pendingSha.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onStatus(PlayerResourcePackStatusEvent event) {
        if (!PACK_ID.equals(event.getID())) {
            return;
        }
        UUID id = event.getPlayer().getUniqueId();
        String sha = pendingSha.getOrDefault(id, "");
        switch (event.getStatus()) {
            case SUCCESSFULLY_LOADED -> states.put(id, new PlayerPack(State.LOADED, sha));
            case DECLINED -> states.put(id, new PlayerPack(State.DECLINED, sha));
            case FAILED_DOWNLOAD, INVALID_URL, FAILED_RELOAD, DISCARDED -> {
                states.put(id, new PlayerPack(State.FAILED, sha));
                log.warning(event.getPlayer().getName() + ": pack " + event.getStatus() + " (" + sha + ") - check pack.public-url / web-server reachability");
            }
            case ACCEPTED, DOWNLOADED -> states.put(id, new PlayerPack(State.PENDING, sha));
        }
    }

    public Map<UUID, PlayerPack> snapshot() {
        return Map.copyOf(states);
    }
}
