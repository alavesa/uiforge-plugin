package dev.uiforge.plugin.api;

import dev.uiforge.plugin.pack.PackContribution;
import dev.uiforge.plugin.pack.PackDelivery;
import dev.uiforge.plugin.pack.PackService;
import dev.uiforge.plugin.screen.ScreenManager;
import dev.uiforge.plugin.screen.ScreenSession;
import dev.uiforge.plugin.vars.VariableProvider;
import dev.uiforge.plugin.vars.VariableRegistry;
import java.util.Optional;
import java.util.function.Function;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

/** Wires the public API to the runtime services. */
public final class UIForgeApiImpl implements UIForgeApi {

    private final ScreenManager screens;
    private final PackDelivery delivery;
    private final PackService packs;
    private final VariableRegistry vars;
    private final Runnable reload;

    public UIForgeApiImpl(ScreenManager screens, PackDelivery delivery, PackService packs, VariableRegistry vars, Runnable reload) {
        this.screens = screens;
        this.delivery = delivery;
        this.packs = packs;
        this.vars = vars;
        this.reload = reload;
    }

    @Override
    public Optional<String> openScreen(Player player, String screenId) {
        return screens.open(player, screenId);
    }

    @Override
    public void closeScreen(Player player) {
        screens.close(player);
    }

    @Override
    public Optional<String> openScreenId(Player player) {
        return screens.session(player.getUniqueId()).map(ScreenSession::screen).map(s -> s.id());
    }

    @Override
    public boolean isPackLoaded(Player player) {
        return delivery.isCurrent(player);
    }

    @Override
    public void registerVariable(String name, Function<Player, String> value) {
        vars.register(name, value);
    }

    @Override
    public void registerVariableProvider(VariableProvider provider) {
        vars.addProvider(provider);
    }

    @Override
    public void unregisterVariableProvider(VariableProvider provider) {
        vars.removeProvider(provider);
    }

    @Override
    public void contributePack(Plugin owner, PackContribution contribution) {
        packs.contribute(contribution);
    }

    @Override
    public void removePackContribution(String id) {
        packs.removeContribution(id);
    }

    @Override
    public void reload() {
        reload.run();
    }
}
