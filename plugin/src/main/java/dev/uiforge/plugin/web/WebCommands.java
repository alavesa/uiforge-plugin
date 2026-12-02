package dev.uiforge.plugin.web;

import dev.uiforge.core.Brand;
import dev.uiforge.plugin.UIForgePlugin;
import dev.uiforge.plugin.command.Subcommand;
import dev.uiforge.plugin.command.UIForgeCommand;
import dev.uiforge.web.TokenService;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import java.util.HashSet;
import java.util.Set;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.entity.Player;

/** {@code /uiforge web}: a one-time, expiring login link scoped to the player's permissions. */
public final class WebCommands {

    private WebCommands() {
    }

    /** Scopes a player gets, from their permission nodes. */
    public static Set<String> scopesFor(Player player) {
        Set<String> scopes = new HashSet<>();
        if (player.hasPermission(Brand.permission("admin"))) {
            scopes.add("admin");
        }
        if (player.hasPermission(Brand.permission("edit"))) {
            scopes.add(WebApi.SCOPE_EDIT);
            scopes.add(WebApi.SCOPE_PREVIEW);
        }
        if (player.hasPermission(Brand.permission("edit.create"))) {
            scopes.add("create");
        }
        if (player.hasPermission(Brand.permission("edit.delete"))) {
            scopes.add(WebApi.SCOPE_DELETE);
        }
        if (player.hasPermission(Brand.permission("edit.actions"))) {
            scopes.add(WebApi.SCOPE_ACTIONS);
        }
        if (player.hasPermission(Brand.permission("web.images"))) {
            scopes.add(WebApi.SCOPE_IMAGES);
        }
        return scopes;
    }

    public static String link(UIForgePlugin plugin, TokenService tokens, Player player) {
        TokenService.Issued issued = tokens.issue(player.getUniqueId(), player.getName(), scopesFor(player));
        return plugin.project().config().web().settings().effectivePublicUrl() + "/login?token=" + issued.token();
    }

    public static void register(UIForgeCommand command, UIForgePlugin plugin, TokenService tokens, WebAuditLog audit) {
        command.add(new Subcommand() {
            public String name() { return "web"; }
            public String usage() { return "web"; }
            public String description() { return "Get a one-time link to the web editor (expires, single use)"; }
            public String permission() { return Brand.permission("web"); }
            public void execute(CommandSourceStack source, String[] args) {
                if (!(source.getSender() instanceof Player player)) {
                    source.getSender().sendMessage(Component.text("Players only.", NamedTextColor.RED));
                    return;
                }
                if (plugin.webServer().isEmpty() || !plugin.webServer().get().isRunning()) {
                    player.sendMessage(Component.text("The web server is not running (web-server.enabled).", NamedTextColor.RED));
                    return;
                }
                String url = link(plugin, tokens, player);
                int ttl = plugin.project().config().web().tokenTtlSeconds();
                audit.record("token_issued", player.getName(), "ttl=" + ttl + "s scopes=" + scopesFor(player));
                player.sendMessage(Component.text("Web editor link (single use, valid " + ttl + " s): ", NamedTextColor.GREEN)
                        .append(Component.text(url, NamedTextColor.AQUA).decorate(TextDecoration.UNDERLINED)
                                .clickEvent(ClickEvent.openUrl(url))));
                if (plugin.project().config().web().settings().isLoopback()) {
                    player.sendMessage(Component.text("The server listens on loopback only: open the link on the machine running the server, "
                            + "or set web-server.public-url behind a reverse proxy.", NamedTextColor.GRAY));
                }
            }
        });
    }
}
