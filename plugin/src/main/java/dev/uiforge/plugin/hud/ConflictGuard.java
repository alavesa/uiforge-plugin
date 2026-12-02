package dev.uiforge.plugin.hud;

import java.util.UUID;

/**
 * Knowledge about other plugins' use of the carriers, fed by the packet layer (Phase 3) and consumed by the HUD
 * manager to re-anchor or yield. The default knows nothing, which is correct on a server where UIForge is alone.
 */
public interface ConflictGuard {

    /** Boss bars shown to the player that are not ours and were added before ours (they push ours down). */
    int foreignBossBarsAbove(UUID player);

    /** True while another plugin wrote the action bar within the yield window. */
    boolean actionBarForeign(UUID player);

    /** True while another plugin wrote the title within the yield window. */
    boolean titleForeign(UUID player);

    ConflictGuard NONE = new ConflictGuard() {
        @Override
        public int foreignBossBarsAbove(UUID player) {
            return 0;
        }

        @Override
        public boolean actionBarForeign(UUID player) {
            return false;
        }

        @Override
        public boolean titleForeign(UUID player) {
            return false;
        }
    };
}
