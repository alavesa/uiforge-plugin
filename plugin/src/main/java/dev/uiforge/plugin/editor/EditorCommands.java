package dev.uiforge.plugin.editor;

import dev.uiforge.core.Brand;
import dev.uiforge.core.schema.ProjectLayout;
import dev.uiforge.plugin.UIForgePlugin;
import dev.uiforge.plugin.command.Subcommand;
import dev.uiforge.plugin.command.UIForgeCommand;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.entity.Player;

/** {@code /uiforge edit <id> | edit new <screen|hud> <id>}. */
public final class EditorCommands {

    private EditorCommands() {
    }

    public static void register(UIForgeCommand command, UIForgePlugin plugin, EditorManager editor) {
        command.add(new Subcommand() {
            public String name() { return "edit"; }
            public String usage() { return "edit <screen|hud> | edit new <screen|hud> <id>"; }
            public String description() { return "Edit a screen or HUD in game (cursor + Dialogs)"; }
            public String permission() { return EditorManager.PERM_EDIT; }
            public void execute(CommandSourceStack source, String[] args) {
                if (!(source.getSender() instanceof Player player)) {
                    source.getSender().sendMessage(Component.text("Players only.", NamedTextColor.RED));
                    return;
                }
                if (args.length == 0) {
                    player.sendMessage(Component.text("Usage: /" + Brand.ID + " " + usage(), NamedTextColor.RED));
                    return;
                }
                Optional<String> err;
                if (args[0].equalsIgnoreCase("new")) {
                    if (args.length < 3) {
                        player.sendMessage(Component.text("Usage: /" + Brand.ID + " edit new <screen|hud> <id>", NamedTextColor.RED));
                        return;
                    }
                    if (!player.hasPermission(EditorManager.PERM_CREATE)) {
                        player.sendMessage(Component.text("You lack " + EditorManager.PERM_CREATE, NamedTextColor.RED));
                        return;
                    }
                    ProjectLayout kind = args[1].equalsIgnoreCase("hud") ? ProjectLayout.HUD : ProjectLayout.SCREEN;
                    err = editor.open(player, kind, args[2].toLowerCase(Locale.ROOT), true);
                } else {
                    String id = args[0].toLowerCase(Locale.ROOT);
                    ProjectLayout kind = plugin.project().huds().containsKey(id) && !plugin.project().screens().containsKey(id)
                            ? ProjectLayout.HUD : ProjectLayout.SCREEN;
                    err = editor.open(player, kind, id, false);
                }
                err.ifPresent(e -> player.sendMessage(Component.text("Cannot edit: " + e, NamedTextColor.RED)));
            }
            public Collection<String> suggest(CommandSourceStack source, String[] args) {
                if (args.length <= 1) {
                    List<String> out = new ArrayList<>(plugin.project().screens().keySet());
                    out.addAll(plugin.project().huds().keySet());
                    out.add("new");
                    return out;
                }
                if (args[0].equalsIgnoreCase("new") && args.length == 2) {
                    return List.of("screen", "hud");
                }
                return List.of();
            }
        });
    }
}
