package dev.uiforge.plugin.command;

import dev.uiforge.core.Brand;
import io.papermc.paper.command.brigadier.BasicCommand;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.command.CommandSender;

/** {@code /uiforge} dispatcher. Subcommands register themselves; help lists what the sender may use. */
public final class UIForgeCommand implements BasicCommand {

    private final Map<String, Subcommand> subcommands = new TreeMap<>();

    public UIForgeCommand add(Subcommand sub) {
        subcommands.put(sub.name().toLowerCase(Locale.ROOT), sub);
        return this;
    }

    @Override
    public void execute(CommandSourceStack source, String[] args) {
        CommandSender sender = source.getSender();
        if (args.length == 0 || args[0].equalsIgnoreCase("help")) {
            help(sender);
            return;
        }
        Subcommand sub = subcommands.get(args[0].toLowerCase(Locale.ROOT));
        if (sub == null) {
            sender.sendMessage(Component.text("Unknown subcommand. ", NamedTextColor.RED)
                    .append(Component.text("/" + Brand.ID + " help", NamedTextColor.GRAY)));
            return;
        }
        if (!sender.hasPermission(sub.permission())) {
            sender.sendMessage(Component.text("You lack " + sub.permission() + ".", NamedTextColor.RED));
            return;
        }
        String[] rest = new String[args.length - 1];
        System.arraycopy(args, 1, rest, 0, rest.length);
        try {
            sub.execute(source, rest);
        } catch (RuntimeException e) {
            sender.sendMessage(Component.text("Command failed: " + e.getMessage(), NamedTextColor.RED));
            throw e;
        }
    }

    @Override
    public Collection<String> suggest(CommandSourceStack source, String[] args) {
        if (args.length <= 1) {
            String prefix = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
            List<String> out = new ArrayList<>();
            for (Subcommand sub : subcommands.values()) {
                if (sub.name().startsWith(prefix) && source.getSender().hasPermission(sub.permission())) {
                    out.add(sub.name());
                }
            }
            return out;
        }
        Subcommand sub = subcommands.get(args[0].toLowerCase(Locale.ROOT));
        if (sub == null || !source.getSender().hasPermission(sub.permission())) {
            return List.of();
        }
        String[] rest = new String[args.length - 1];
        System.arraycopy(args, 1, rest, 0, rest.length);
        return sub.suggest(source, rest);
    }

    @Override
    public String permission() {
        return Brand.permission("use");
    }

    private void help(CommandSender sender) {
        sender.sendMessage(Component.text(Brand.NAME + " commands", NamedTextColor.GOLD));
        for (Subcommand sub : subcommands.values()) {
            if (sender.hasPermission(sub.permission())) {
                sender.sendMessage(Component.text("/" + Brand.ID + " " + sub.usage(), NamedTextColor.YELLOW)
                        .append(Component.text(" - " + sub.description(), NamedTextColor.GRAY)));
            }
        }
    }
}
