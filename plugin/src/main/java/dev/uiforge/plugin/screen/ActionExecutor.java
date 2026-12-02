package dev.uiforge.plugin.screen;

import dev.uiforge.core.Brand;
import dev.uiforge.core.model.Action;
import dev.uiforge.core.model.SoundRef;
import dev.uiforge.core.text.TextTemplate;
import dev.uiforge.plugin.config.PluginConfig;
import dev.uiforge.plugin.render.PlayerRenderState;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Supplier;
import java.util.logging.Logger;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.SoundCategory;
import org.bukkit.entity.Player;

/**
 * Runs button actions on the main thread with the policy from the brief: per-element cooldown, placeholder values
 * sanitised before they enter a command, {@code run-as-console} refused unless configured and the clicker is an
 * admin, every console command audit-logged.
 */
public final class ActionExecutor {

    private final Logger log;
    private final Supplier<PluginConfig> config;
    private final BiConsumer<Player, String> openScreen;
    private final java.util.function.Consumer<Player> closeScreen;
    private final Map<UUID, Map<String, Long>> cooldowns = new HashMap<>();

    public ActionExecutor(Logger log, Supplier<PluginConfig> config, BiConsumer<Player, String> openScreen,
                          java.util.function.Consumer<Player> closeScreen) {
        this.log = log;
        this.config = config;
        this.openScreen = openScreen;
        this.closeScreen = closeScreen;
    }

    /** Executes {@code actions} for a click on {@code elementId}. Returns false when the cooldown swallowed it. */
    public boolean execute(Player player, String elementId, List<Action> actions, PlayerRenderState text, long tick) {
        if (actions.isEmpty()) {
            return true;
        }
        Map<String, Long> perPlayer = cooldowns.computeIfAbsent(player.getUniqueId(), k -> new HashMap<>());
        long last = perPlayer.getOrDefault(elementId, Long.MIN_VALUE);
        int cooldown = config.get().actions().commandCooldownTicks();
        if (tick - last < cooldown) {
            return false;
        }
        perPlayer.put(elementId, tick);
        for (Action action : actions) {
            run(player, action, text);
        }
        return true;
    }

    private void run(Player player, Action action, PlayerRenderState text) {
        switch (action) {
            case Action.Command c -> {
                String cmd = expandCommand(c.command(), text);
                Bukkit.dispatchCommand(player, cmd);
            }
            case Action.RunAsConsole c -> {
                if (!config.get().actions().allowRunAsConsole()) {
                    log.warning("run-as-console refused for " + player.getName() + " (actions.allow-run-as-console is false): " + c.command());
                    return;
                }
                if (!player.hasPermission(Brand.permission("admin"))) {
                    log.warning("run-as-console refused for " + player.getName() + " (missing " + Brand.permission("admin") + "): " + c.command());
                    return;
                }
                String cmd = expandCommand(c.command(), text);
                log.info("run-as-console by " + player.getName() + ": /" + cmd);
                Bukkit.dispatchCommand(Bukkit.getConsoleSender(), cmd);
            }
            case Action.OpenScreen o -> openScreen.accept(player, o.screen());
            case Action.Close c -> closeScreen.accept(player);
            case Action.Sound s -> play(player, s.sound());
            case Action.Message m -> player.sendMessage(Component.text(text.render(m.text())));
        }
    }

    /** Expands placeholders with sanitised values and strips a leading slash. */
    static String expandCommand(String template, PlayerRenderState text) {
        TextTemplate t = TextTemplate.parse(template);
        String expanded = t.render(key -> null, name -> {
            String v = text.render("{var:" + name + "}");
            return TextTemplate.sanitizeForCommand(v);
        });
        // lang refs in commands are rendered too (they are operator-authored text)
        expanded = text.render(expanded);
        return expanded.startsWith("/") ? expanded.substring(1) : expanded;
    }

    public static void play(Player player, SoundRef sound) {
        SoundCategory category = switch (sound.category().toLowerCase(Locale.ROOT)) {
            case "master" -> SoundCategory.MASTER;
            case "music" -> SoundCategory.MUSIC;
            case "record" -> SoundCategory.RECORDS;
            case "weather" -> SoundCategory.WEATHER;
            case "block" -> SoundCategory.BLOCKS;
            case "hostile" -> SoundCategory.HOSTILE;
            case "neutral" -> SoundCategory.NEUTRAL;
            case "player" -> SoundCategory.PLAYERS;
            case "ambient" -> SoundCategory.AMBIENT;
            case "voice" -> SoundCategory.VOICE;
            default -> SoundCategory.UI;
        };
        player.playSound(player.getLocation(), sound.sound(), category, sound.volume(), sound.pitch());
    }

    public void forget(UUID player) {
        cooldowns.remove(player);
    }
}
