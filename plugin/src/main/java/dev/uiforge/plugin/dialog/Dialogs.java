package dev.uiforge.plugin.dialog;

import dev.uiforge.core.Brand;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.event.player.PlayerCustomClickEvent;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;

/**
 * Paper Dialog helpers plus a router for custom click actions. Action keys are
 * {@code uiforge:dialog/<handler>/<arg>}: the handler name selects the callback, the rest is passed as the argument,
 * so no per-dialog server state is needed (client-verified pattern, docs/VERSION_NOTES.md).
 */
public final class Dialogs implements Listener {

    public interface Handler {
        /** @param arg the part of the key after the handler name (may be empty); response holds form inputs */
        void handle(Player player, String arg, PlayerCustomClickEvent event);
    }

    private static final String PREFIX = "dialog/";
    private final Map<String, Handler> handlers = new ConcurrentHashMap<>();

    public void register(String name, Handler handler) {
        handlers.put(name, handler);
    }

    /** Key for a custom action: {@code uiforge:dialog/<handler>/<arg>}. Only [a-z0-9_.-/] survive in the arg. */
    @SuppressWarnings("PatternValidation")
    public static Key action(String handler, String arg) {
        String safe = arg.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9_./-]", "_");
        return Key.key(Brand.NAMESPACE, PREFIX + handler + (safe.isEmpty() ? "" : "/" + safe));
    }

    public static DialogAction customClick(String handler, String arg) {
        return DialogAction.customClick(action(handler, arg), null);
    }

    @EventHandler
    public void onClick(PlayerCustomClickEvent event) {
        Key id = event.getIdentifier();
        if (!id.namespace().equals(Brand.NAMESPACE) || !id.value().startsWith(PREFIX)) {
            return;
        }
        String rest = id.value().substring(PREFIX.length());
        int slash = rest.indexOf('/');
        String name = slash < 0 ? rest : rest.substring(0, slash);
        String arg = slash < 0 ? "" : rest.substring(slash + 1);
        Handler handler = handlers.get(name);
        if (handler == null) {
            return;
        }
        Optional<Player> player = playerOf(event);
        player.ifPresent(p -> handler.handle(p, arg, event));
    }

    private static Optional<Player> playerOf(PlayerCustomClickEvent event) {
        if (event.getCommonConnection() instanceof io.papermc.paper.connection.PlayerGameConnection game) {
            return Optional.ofNullable(game.getPlayer());
        }
        return Optional.empty();
    }

    /** A notice: title, one or more body lines, one button that runs a custom action. */
    public static Dialog notice(Component title, List<Component> body, Component button, String handler, String arg) {
        return Dialog.create(b -> b.empty()
                .base(DialogBase.builder(title)
                        .canCloseWithEscape(true)
                        .body(body.stream().map(c -> (DialogBody) DialogBody.plainMessage(c, 300)).toList())
                        .build())
                .type(DialogType.notice(ActionButton.builder(button).width(150).action(customClick(handler, arg)).build())));
    }

    /** Yes/no confirmation. */
    public static Dialog confirm(Component title, List<Component> body, Component yes, Component no, String handler, String yesArg, String noArg) {
        return Dialog.create(b -> b.empty()
                .base(DialogBase.builder(title)
                        .canCloseWithEscape(true)
                        .body(body.stream().map(c -> (DialogBody) DialogBody.plainMessage(c, 300)).toList())
                        .build())
                .type(DialogType.confirmation(
                        ActionButton.builder(yes).width(120).action(customClick(handler, yesArg)).build(),
                        ActionButton.builder(no).width(120).action(customClick(handler, noArg)).build())));
    }

    /** Multi-action menu: buttons in {@code columns} columns, each running a custom action with its own arg. */
    public static Dialog menu(Component title, List<Component> body, List<Map.Entry<Component, String>> buttons, String handler,
                              int columns, Optional<Map.Entry<Component, String>> exit) {
        List<ActionButton> actions = buttons.stream()
                .map(e -> ActionButton.builder(e.getKey()).width(150).action(customClick(handler, e.getValue())).build())
                .toList();
        var type = DialogType.multiAction(actions).columns(Math.max(1, columns));
        exit.ifPresent(e -> type.exitAction(ActionButton.builder(e.getKey()).width(150).action(customClick(handler, e.getValue())).build()));
        return Dialog.create(b -> b.empty()
                .base(DialogBase.builder(title)
                        .canCloseWithEscape(true)
                        .body(body.stream().map(c -> (DialogBody) DialogBody.plainMessage(c, 300)).toList())
                        .build())
                .type(type.build()));
    }

    public static void show(Player player, Dialog dialog) {
        player.showDialog(dialog);
    }

    public static BiConsumer<Player, Dialog> shower() {
        return Dialogs::show;
    }
}
