package dev.uiforge.plugin.api;

import dev.uiforge.plugin.pack.PackContribution;
import dev.uiforge.plugin.vars.VariableProvider;
import java.util.Optional;
import java.util.function.Function;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

/**
 * Public API for other plugins. Obtain with {@link #get()} after UIForge has enabled (declare a soft dependency).
 *
 * <pre>{@code
 * UIForgeApi api = UIForgeApi.get().orElseThrow();
 * api.registerVariable("coins", player -> String.valueOf(economy.balance(player)));
 * api.openScreen(player, "shop");
 * api.contributePack(myPlugin, new PackContribution("myplugin", Map.of("assets/myplugin/font/icons.json", bytes)));
 * }</pre>
 */
public interface UIForgeApi {

    /** The registered API, empty if UIForge is not enabled. */
    static Optional<UIForgeApi> get() {
        return Optional.ofNullable(Bukkit.getServicesManager().load(UIForgeApi.class));
    }

    /** Opens a screen; returns a reason when it did not open (unknown, no permission, pack not loaded). */
    Optional<String> openScreen(Player player, String screenId);

    void closeScreen(Player player);

    /** The id of the screen the player has open. */
    Optional<String> openScreenId(Player player);

    /** True when the player has the current generated pack loaded. */
    boolean isPackLoaded(Player player);

    /** Registers a single named variable usable as {@code {var:name}} and {@code var('name')}. */
    void registerVariable(String name, Function<Player, String> value);

    void registerVariableProvider(VariableProvider provider);

    void unregisterVariableProvider(VariableProvider provider);

    /**
     * Adds files to the generated pack (merge API). Entries under {@code assets/uiforge/} or named
     * {@code pack.mcmeta} are rejected and logged; everything else is zipped as given. Re-contributing with the same
     * id replaces the previous contribution. The pack is rebuilt (debounced) and re-sent to players.
     */
    void contributePack(Plugin owner, PackContribution contribution);

    void removePackContribution(String id);

    /** Reloads every file from the data folder and rebuilds the pack. */
    void reload();
}
