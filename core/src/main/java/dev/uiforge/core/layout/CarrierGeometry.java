package dev.uiforge.core.layout;

import dev.uiforge.core.model.Carrier;

/**
 * Where the client draws a carrier's text, in viewport pixels, from the 26.3 client (docs/VERSION_NOTES.md):
 * boss bar k: bar at y = 12 + 19k, name 9 px above it; action bar: top at height - 68; title: 4x scaled, top at
 * centre - 10 title px; subtitle: 2x scaled, top at centre + 5 subtitle px. All carriers centre their text on x.
 *
 * @param carrier the carrier
 * @param originX viewport x of the text centre
 * @param originY viewport y of the text top (where a glyph with the base ascent starts)
 * @param scale   client scale factor (1, 2 or 4); glyph-space units are {@code scale} viewport px
 */
public record CarrierGeometry(Carrier carrier, int originX, int originY, int scale) {

    public static final int BOSSBAR_FIRST_Y = 12;
    public static final int BOSSBAR_STEP = 19;
    public static final int BOSSBAR_NAME_OFFSET = 9;
    public static final int ACTION_BAR_BOTTOM_OFFSET = 68;
    public static final int TITLE_OFFSET = -10;
    public static final int SUBTITLE_OFFSET = 5;

    public static CarrierGeometry bossBar(Viewport vp, int slot) {
        return new CarrierGeometry(Carrier.BOSSBAR, vp.centerX(),
                BOSSBAR_FIRST_Y + BOSSBAR_STEP * slot - BOSSBAR_NAME_OFFSET, 1);
    }

    public static CarrierGeometry actionBar(Viewport vp) {
        return new CarrierGeometry(Carrier.ACTION_BAR, vp.centerX(), vp.height() - ACTION_BAR_BOTTOM_OFFSET, 1);
    }

    public static CarrierGeometry title(Viewport vp) {
        return new CarrierGeometry(Carrier.TITLE, vp.centerX(), vp.centerY() + TITLE_OFFSET * 4, 4);
    }

    public static CarrierGeometry subtitle(Viewport vp) {
        return new CarrierGeometry(Carrier.SUBTITLE, vp.centerX(), vp.centerY() + SUBTITLE_OFFSET * 2, 2);
    }

    /** Number of boss bar slots that fit before the client stops drawing bars (y reaches height / 3). */
    public static int bossBarSlots(Viewport vp) {
        int slots = 0;
        for (int y = BOSSBAR_FIRST_Y; y < vp.height() / 3; y += BOSSBAR_STEP) {
            slots++;
        }
        return slots;
    }
}
