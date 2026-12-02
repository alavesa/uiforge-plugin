package dev.uiforge.plugin.cursor;

import dev.uiforge.core.Brand;
import dev.uiforge.plugin.UIForgePlugin;
import dev.uiforge.plugin.command.Subcommand;
import dev.uiforge.plugin.command.UIForgeCommand;
import dev.uiforge.plugin.dialog.Dialogs;
import dev.uiforge.plugin.player.PlayerData;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalDouble;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

/** Phase 3 subcommands: calibrate, lab, failsafe, cursor. */
public final class CursorCommands {

    private CursorCommands() {
    }

    public static void register(UIForgeCommand command, UIForgePlugin plugin, CursorEngine engine, CursorLab lab, Calibration calibration,
                                Dialogs dialogs) {
        dialogs.register("calibrate", (player, arg, event) -> {
            if (arg.equals("start")) {
                plugin.screens().openCalibration(player);
            }
        });
        command.add(new Subcommand() {
            public String name() { return "calibrate"; }
            public String usage() { return "calibrate"; }
            public String description() { return "Measure your screen size so edge-anchored elements land exactly"; }
            public String permission() { return Brand.permission("calibrate"); }
            public void execute(CommandSourceStack source, String[] args) {
                if (!(source.getSender() instanceof Player player)) {
                    source.getSender().sendMessage(Component.text("Players only.", NamedTextColor.RED));
                    return;
                }
                if (!plugin.delivery().isCurrent(player)) {
                    player.sendMessage(Component.text("Accept the resource pack first.", NamedTextColor.RED));
                    return;
                }
                Dialogs.show(player, Dialogs.notice(Component.text("Screen calibration"), List.of(
                        Component.text("Your camera will be held still and a cursor appears."),
                        Component.text("Move the cursor to the LEFT edge of your screen and click; then the RIGHT edge; then the BOTTOM edge."),
                        Component.text("Press F at any time to cancel. Takes about 20 seconds.")),
                        Component.text("Start"), "calibrate", "start"));
            }
        });
        command.add(new Subcommand() {
            public String name() { return "lab"; }
            public String usage() { return "lab [seconds]"; }
            public String description() { return "Measure the camera strategies (packet rate, corrections, jitter) and print a report"; }
            public String permission() { return Brand.permission("lab"); }
            public void execute(CommandSourceStack source, String[] args) {
                if (!(source.getSender() instanceof Player player)) {
                    source.getSender().sendMessage(Component.text("Players only.", NamedTextColor.RED));
                    return;
                }
                int seconds = 10;
                if (args.length > 0) {
                    try {
                        seconds = Integer.parseInt(args[0]);
                    } catch (NumberFormatException e) {
                        player.sendMessage(Component.text("Seconds must be a number.", NamedTextColor.RED));
                        return;
                    }
                }
                Optional<String> err = lab.start(player, seconds,
                        mode -> plugin.screens().openLab(player, mode),
                        () -> plugin.screens().close(player),
                        result -> { });
                err.ifPresent(e -> player.sendMessage(Component.text("Lab not started: " + e, NamedTextColor.RED)));
            }
        });
        command.add(new Subcommand() {
            public String name() { return "failsafe"; }
            public String usage() { return "failsafe <player|all>"; }
            public String description() { return "Force a player out of cursor mode and restore their state"; }
            public String permission() { return Brand.permission("failsafe"); }
            public void execute(CommandSourceStack source, String[] args) {
                CommandSender sender = source.getSender();
                if (args.length < 1) {
                    sender.sendMessage(Component.text("Usage: /" + Brand.ID + " " + usage(), NamedTextColor.RED));
                    return;
                }
                int n = 0;
                for (Player p : Bukkit.getOnlinePlayers()) {
                    if (args[0].equalsIgnoreCase("all") || p.getName().equalsIgnoreCase(args[0])) {
                        boolean had = engine.session(p.getUniqueId()).isPresent();
                        plugin.screens().close(p);
                        engine.exit(p, "failsafe");
                        engine.restoreIfLeftOver(p);
                        if (had) {
                            n++;
                        }
                    }
                }
                sender.sendMessage(Component.text("Failsafe applied to " + n + " session(s).", NamedTextColor.GREEN));
            }
            public Collection<String> suggest(CommandSourceStack source, String[] args) {
                List<String> names = new java.util.ArrayList<>(Bukkit.getOnlinePlayers().stream().map(Player::getName).toList());
                names.add("all");
                return names;
            }
        });
        command.add(new Subcommand() {
            public String name() { return "cursor"; }
            public String usage() { return "cursor <mode|renderer|sensitivity|reset> [value]"; }
            public String description() { return "Your personal cursor settings (mode AUTO|RECENTER|CAMERA_PIN|SLOT_GRID, renderer AUTO|GLYPH|DISPLAY)"; }
            public String permission() { return Brand.permission("use"); }
            public void execute(CommandSourceStack source, String[] args) {
                if (!(source.getSender() instanceof Player player)) {
                    source.getSender().sendMessage(Component.text("Players only.", NamedTextColor.RED));
                    return;
                }
                PlayerData data = plugin.playerData().get(player.getUniqueId());
                if (args.length == 0) {
                    player.sendMessage(Component.text("Cursor: mode " + data.cursor().mode().orElse("AUTO") + " (effective "
                            + engine.resolveMode(player, Optional.empty()) + "), renderer " + data.cursor().renderer().orElse("AUTO")
                            + " (effective " + engine.resolveRenderer(player) + "), sensitivity "
                            + data.cursor().sensitivity().orElse(engine.settings().sensitivity()), NamedTextColor.YELLOW));
                    return;
                }
                PlayerData.CursorOverrides c = data.cursor();
                try {
                    switch (args[0].toLowerCase(Locale.ROOT)) {
                        case "mode" -> {
                            CursorSettings.Mode m = CursorSettings.Mode.valueOf(args[1].toUpperCase(Locale.ROOT));
                            c = new PlayerData.CursorOverrides(m == CursorSettings.Mode.AUTO ? Optional.empty() : Optional.of(m.name()), c.renderer(), c.sensitivity());
                        }
                        case "renderer" -> {
                            CursorSettings.RendererKind r = CursorSettings.RendererKind.valueOf(args[1].toUpperCase(Locale.ROOT));
                            c = new PlayerData.CursorOverrides(c.mode(), r == CursorSettings.RendererKind.AUTO ? Optional.empty() : Optional.of(r.name()), c.sensitivity());
                        }
                        case "sensitivity" -> {
                            double v = Double.parseDouble(args[1]);
                            if (v <= 0 || v > 100) {
                                throw new IllegalArgumentException("0 < sensitivity <= 100");
                            }
                            c = new PlayerData.CursorOverrides(c.mode(), c.renderer(), OptionalDouble.of(v));
                        }
                        case "reset" -> c = PlayerData.CursorOverrides.NONE;
                        default -> throw new IllegalArgumentException("unknown setting " + args[0]);
                    }
                } catch (RuntimeException e) {
                    player.sendMessage(Component.text("Usage: /" + Brand.ID + " " + usage() + " (" + e.getMessage() + ")", NamedTextColor.RED));
                    return;
                }
                plugin.playerData().save(player.getUniqueId(), data.withCursor(c), plugin.scheduler()::runAsync);
                player.sendMessage(Component.text("Saved. Takes effect on the next menu.", NamedTextColor.GREEN));
            }
            public Collection<String> suggest(CommandSourceStack source, String[] args) {
                if (args.length <= 1) {
                    return List.of("mode", "renderer", "sensitivity", "reset");
                }
                return switch (args[0].toLowerCase(Locale.ROOT)) {
                    case "mode" -> List.of("AUTO", "RECENTER", "CAMERA_PIN", "SLOT_GRID");
                    case "renderer" -> List.of("AUTO", "GLYPH", "DISPLAY");
                    case "sensitivity" -> List.of("2", "4", "8");
                    default -> List.of();
                };
            }
        });
    }
}
