package dev.uiforge.plugin.vars;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;
import org.bukkit.Bukkit;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.Player;

/** Built-in variables plus registered providers. Lookup order: named functions, then providers in registration order. */
public final class VariableRegistry {

    private final Map<String, Function<Player, String>> named = new ConcurrentHashMap<>();
    private final List<VariableProvider> providers = new CopyOnWriteArrayList<>();

    public VariableRegistry() {
        register("player_name", Player::getName);
        register("display_name", p -> net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText().serialize(p.displayName()));
        register("health", p -> whole(p.getHealth()));
        register("max_health", p -> {
            var attr = p.getAttribute(Attribute.MAX_HEALTH);
            return whole(attr == null ? 20 : attr.getValue());
        });
        register("food", p -> Integer.toString(p.getFoodLevel()));
        register("level", p -> Integer.toString(p.getLevel()));
        register("xp", p -> Integer.toString(Math.round(p.getExp() * 100)));
        register("world", p -> p.getWorld().getName());
        register("x", p -> Integer.toString(p.getLocation().getBlockX()));
        register("y", p -> Integer.toString(p.getLocation().getBlockY()));
        register("z", p -> Integer.toString(p.getLocation().getBlockZ()));
        register("gamemode", p -> p.getGameMode().name());
        register("ping", p -> Integer.toString(p.getPing()));
        register("online", p -> Integer.toString(Bukkit.getOnlinePlayers().size()));
        register("max_players", p -> Integer.toString(Bukkit.getMaxPlayers()));
        register("time", p -> Long.toString(p.getWorld().getTime()));
        register("clock", p -> {
            long t = (p.getWorld().getTime() + 6000) % 24000;
            return String.format(Locale.ROOT, "%02d:%02d", t / 1000, (t % 1000) * 60 / 1000);
        });
        register("locale", p -> p.locale().toString());
    }

    public void register(String name, Function<Player, String> fn) {
        named.put(name, fn);
    }

    public void addProvider(VariableProvider provider) {
        providers.add(provider);
    }

    public void removeProvider(VariableProvider provider) {
        providers.remove(provider);
    }

    /** Value or null when unknown (templates render it as the empty string). */
    public String resolve(Player player, String name) {
        Function<Player, String> fn = named.get(name);
        if (fn != null) {
            try {
                return fn.apply(player);
            } catch (RuntimeException e) {
                return "";
            }
        }
        for (VariableProvider p : providers) {
            Optional<String> v = p.resolve(player, name);
            if (v.isPresent()) {
                return v.get();
            }
        }
        return null;
    }

    private static String whole(double d) {
        return Integer.toString((int) Math.ceil(d));
    }
}
