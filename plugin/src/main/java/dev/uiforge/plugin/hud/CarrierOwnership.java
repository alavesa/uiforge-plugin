package dev.uiforge.plugin.hud;

import java.util.UUID;

/**
 * Lets the HUD tell the packet watch that the next carrier packet on a player's connection is ours, so foreign
 * writes can be told apart (the write happens asynchronously on the network thread, so a counter is the only
 * reliable correlation). The default does nothing, for servers without the packet layer.
 */
public interface CarrierOwnership {
    void expectBossBarAdd(UUID player);

    void expectActionBar(UUID player);

    void expectTitle(UUID player);

    CarrierOwnership NONE = new CarrierOwnership() {
        @Override
        public void expectBossBarAdd(UUID player) {
        }

        @Override
        public void expectActionBar(UUID player) {
        }

        @Override
        public void expectTitle(UUID player) {
        }
    };
}
