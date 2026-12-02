package dev.uiforge.plugin.player;

import dev.uiforge.core.layout.Viewport;
import dev.uiforge.plugin.config.PluginConfig;
import java.util.UUID;
import java.util.function.Supplier;

/** Viewport per player: calibration when present, configured defaults otherwise. */
public final class PlayerViewports {

    private final PlayerDataStore store;
    private final Supplier<PluginConfig> config;

    public PlayerViewports(PlayerDataStore store, Supplier<PluginConfig> config) {
        this.store = store;
        this.config = config;
    }

    public Viewport of(UUID player) {
        return store.get(player).calibration().map(PlayerData.Calibration::viewport).orElseGet(this::defaultViewport);
    }

    public Viewport defaultViewport() {
        PluginConfig.Calibration c = config.get().calibration();
        return new Viewport(c.defaultGuiWidth(), c.defaultGuiHeight(), false);
    }
}
