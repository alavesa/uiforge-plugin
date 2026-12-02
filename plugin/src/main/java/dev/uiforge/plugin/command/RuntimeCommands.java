package dev.uiforge.plugin.command;

import dev.uiforge.core.Brand;
import dev.uiforge.core.Diagnostic;
import dev.uiforge.plugin.UIForgePlugin;
import dev.uiforge.plugin.pack.PackDelivery;
import dev.uiforge.plugin.project.Project;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

/** Phase 2 subcommands: reload, open, close, list, pack, info. */
public final class RuntimeCommands {

    private RuntimeCommands() {
    }

    public static void register(UIForgeCommand command, UIForgePlugin plugin) {
        command.add(new Subcommand() {
            public String name() { return "reload"; }
            public String usage() { return "reload"; }
            public String description() { return "Reload all files and rebuild the pack"; }
            public String permission() { return Brand.permission("reload"); }
            public void execute(CommandSourceStack source, String[] args) {
                Project p = plugin.reloadProject();
                long errors = p.problems().stream().filter(Diagnostic::isError).count();
                source.getSender().sendMessage(Component.text("Reloaded: " + p.screens().size() + " screens, " + p.huds().size()
                        + " HUDs, " + p.imageInfos().size() + " images" + (errors > 0 ? ", " + errors + " errors (see console)" : ""),
                        errors > 0 ? NamedTextColor.YELLOW : NamedTextColor.GREEN));
            }
        });
        command.add(new Subcommand() {
            public String name() { return "open"; }
            public String usage() { return "open <screen> [player]"; }
            public String description() { return "Open a screen for yourself or another player"; }
            public String permission() { return Brand.permission("use"); }
            public void execute(CommandSourceStack source, String[] args) {
                CommandSender sender = source.getSender();
                if (args.length < 1) {
                    sender.sendMessage(Component.text("Usage: /" + Brand.ID + " " + usage(), NamedTextColor.RED));
                    return;
                }
                Player target;
                if (args.length >= 2) {
                    if (!sender.hasPermission(Brand.permission("admin"))) {
                        sender.sendMessage(Component.text("Opening screens for others needs " + Brand.permission("admin"), NamedTextColor.RED));
                        return;
                    }
                    target = Bukkit.getPlayerExact(args[1]);
                    if (target == null) {
                        sender.sendMessage(Component.text("Player not found: " + args[1], NamedTextColor.RED));
                        return;
                    }
                } else if (sender instanceof Player p) {
                    target = p;
                } else {
                    sender.sendMessage(Component.text("Console must name a player.", NamedTextColor.RED));
                    return;
                }
                plugin.screens().open(target, args[0]).ifPresent(reason ->
                        sender.sendMessage(Component.text("Could not open: " + reason, NamedTextColor.RED)));
            }
            public Collection<String> suggest(CommandSourceStack source, String[] args) {
                if (args.length <= 1) {
                    return screenIds(plugin, args.length == 0 ? "" : args[0]);
                }
                return playerNames(args[1]);
            }
        });
        command.add(new Subcommand() {
            public String name() { return "close"; }
            public String usage() { return "close [player]"; }
            public String description() { return "Close the open screen"; }
            public String permission() { return Brand.permission("use"); }
            public void execute(CommandSourceStack source, String[] args) {
                CommandSender sender = source.getSender();
                Player target = args.length >= 1 && sender.hasPermission(Brand.permission("admin"))
                        ? Bukkit.getPlayerExact(args[0]) : sender instanceof Player p ? p : null;
                if (target == null) {
                    sender.sendMessage(Component.text("Player not found.", NamedTextColor.RED));
                    return;
                }
                plugin.screens().close(target);
            }
            public Collection<String> suggest(CommandSourceStack source, String[] args) {
                return playerNames(args.length == 0 ? "" : args[0]);
            }
        });
        command.add(new Subcommand() {
            public String name() { return "list"; }
            public String usage() { return "list"; }
            public String description() { return "List screens and HUD layers"; }
            public String permission() { return Brand.permission("use"); }
            public void execute(CommandSourceStack source, String[] args) {
                Project p = plugin.project();
                source.getSender().sendMessage(Component.text("Screens: " + String.join(", ", p.screens().keySet()), NamedTextColor.YELLOW));
                source.getSender().sendMessage(Component.text("HUDs: " + String.join(", ", p.huds().keySet()), NamedTextColor.YELLOW));
            }
        });
        command.add(new Subcommand() {
            public String name() { return "pack"; }
            public String usage() { return "pack [status|rebuild|send]"; }
            public String description() { return "Show pack status, force a rebuild, or re-send it to yourself"; }
            public String permission() { return Brand.permission("admin"); }
            public void execute(CommandSourceStack source, String[] args) {
                CommandSender sender = source.getSender();
                String action = args.length == 0 ? "status" : args[0];
                switch (action) {
                    case "rebuild" -> {
                        plugin.packs().buildNow();
                        sender.sendMessage(Component.text("Pack build started.", NamedTextColor.GREEN));
                    }
                    case "send" -> {
                        if (sender instanceof Player p) {
                            plugin.delivery().send(p);
                            sender.sendMessage(Component.text("Pack sent.", NamedTextColor.GREEN));
                        }
                    }
                    default -> {
                        var current = plugin.packs().current();
                        if (current.isEmpty()) {
                            sender.sendMessage(Component.text("No pack built yet.", NamedTextColor.RED));
                        } else {
                            var c = current.get();
                            sender.sendMessage(Component.text("Pack " + c.sha1().substring(0, 12) + ": " + c.stats().providers()
                                    + " providers, " + c.stats().textures() + " textures, " + c.stats().bytes() / 1024 + " KiB", NamedTextColor.YELLOW));
                            sender.sendMessage(Component.text("URL: " + plugin.delivery().url(c), NamedTextColor.GRAY));
                        }
                        List<String> states = new ArrayList<>();
                        for (Player p : Bukkit.getOnlinePlayers()) {
                            PackDelivery.PlayerPack s = plugin.delivery().state(p.getUniqueId());
                            states.add(p.getName() + "=" + s.state());
                        }
                        sender.sendMessage(Component.text("Players: " + (states.isEmpty() ? "none online" : String.join(", ", states)), NamedTextColor.GRAY));
                        for (Diagnostic d : plugin.packs().lastDiagnostics()) {
                            sender.sendMessage(Component.text(d.display(), d.isError() ? NamedTextColor.RED : NamedTextColor.GRAY));
                        }
                    }
                }
            }
            public Collection<String> suggest(CommandSourceStack source, String[] args) {
                return List.of("status", "rebuild", "send");
            }
        });
        command.add(new Subcommand() {
            public String name() { return "info"; }
            public String usage() { return "info"; }
            public String description() { return "Version, web server and internals status"; }
            public String permission() { return Brand.permission("admin"); }
            public void execute(CommandSourceStack source, String[] args) {
                CommandSender sender = source.getSender();
                sender.sendMessage(Component.text(Brand.NAME + " " + plugin.getPluginMeta().getVersion(), NamedTextColor.GOLD));
                sender.sendMessage(Component.text("Server internals: " + (plugin.nmsProbe().available() ? "resolved" : "MISSING "
                        + plugin.nmsProbe().problems()), plugin.nmsProbe().available() ? NamedTextColor.GREEN : NamedTextColor.RED));
                sender.sendMessage(Component.text("Web server: " + (plugin.webServer().map(w -> w.isRunning()
                        ? "listening on " + w.settings().bindAddress() + ":" + w.port() : "stopped").orElse("disabled")), NamedTextColor.YELLOW));
                sender.sendMessage(Component.text("Glyphs allocated: " + plugin.packs().allocator().allocatedCount()
                        + ", requirements: " + plugin.packs().requirementCount(), NamedTextColor.GRAY));
            }
        });
    }

    static List<String> screenIds(UIForgePlugin plugin, String prefix) {
        return plugin.project().screens().keySet().stream().filter(s -> s.startsWith(prefix)).toList();
    }

    static List<String> playerNames(String prefix) {
        return Bukkit.getOnlinePlayers().stream().map(Player::getName)
                .filter(n -> n.toLowerCase().startsWith(prefix.toLowerCase())).toList();
    }
}
