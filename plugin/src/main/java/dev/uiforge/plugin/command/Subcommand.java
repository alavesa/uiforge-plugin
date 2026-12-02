package dev.uiforge.plugin.command;

import io.papermc.paper.command.brigadier.CommandSourceStack;
import java.util.Collection;
import java.util.List;

/** One {@code /uiforge <name>} subcommand. Later phases add theirs through {@link UIForgeCommand#add}. */
public interface Subcommand {
    String name();

    String usage();

    String description();

    /** Permission node required (full node, e.g. {@code uiforge.edit}). */
    String permission();

    void execute(CommandSourceStack source, String[] args);

    default Collection<String> suggest(CommandSourceStack source, String[] args) {
        return List.of();
    }
}
