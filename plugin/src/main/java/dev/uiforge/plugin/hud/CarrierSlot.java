package dev.uiforge.plugin.hud;

import dev.uiforge.core.model.Carrier;

/** A concrete place to put text: one of the boss bar slots, the action bar, the title or the subtitle. */
public record CarrierSlot(Carrier carrier, int index) implements Comparable<CarrierSlot> {

    public static final CarrierSlot ACTION_BAR = new CarrierSlot(Carrier.ACTION_BAR, 0);
    public static final CarrierSlot TITLE = new CarrierSlot(Carrier.TITLE, 0);
    public static final CarrierSlot SUBTITLE = new CarrierSlot(Carrier.SUBTITLE, 0);

    public static CarrierSlot bossBar(int index) {
        return new CarrierSlot(Carrier.BOSSBAR, index);
    }

    @Override
    public int compareTo(CarrierSlot o) {
        int c = carrier.compareTo(o.carrier);
        return c != 0 ? c : Integer.compare(index, o.index);
    }

    @Override
    public String toString() {
        return carrier == Carrier.BOSSBAR ? "BOSSBAR" + index : carrier.name();
    }
}
