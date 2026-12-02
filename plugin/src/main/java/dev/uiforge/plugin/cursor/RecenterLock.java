package dev.uiforge.plugin.cursor;

import dev.uiforge.nms.PacketInterceptor;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.bukkit.Location;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Player;

/**
 * Strategy A. The player sits on an invisible marker stand (no movement), the packet layer swallows every rotation
 * packet (the server player never turns), deltas accumulate into the cursor, and when the client has drifted more
 * than {@code recenter-degrees} from the centre a rotation correction with a teleport id snaps it back. The accept
 * handshake makes every delta exact even while a correction is in flight.
 */
public final class RecenterLock implements CameraLock {

    private static final AtomicInteger TELEPORT_IDS = new AtomicInteger(PacketInterceptor.TELEPORT_ID_BASE);

    private final PacketInterceptor packets;
    private final double recenterDegrees;

    public RecenterLock(PacketInterceptor packets, double recenterDegrees) {
        this.packets = packets;
        this.recenterDegrees = recenterDegrees;
    }

    @Override
    public CursorSettings.Mode mode() {
        return CursorSettings.Mode.RECENTER;
    }

    @Override
    public void engage(CursorSession session) {
        Player player = session.player();
        Location loc = player.getLocation();
        ArmorStand seat = Stands.spawn(loc, null, true);
        if (!seat.addPassenger(player)) {
            seat.remove();
            throw new IllegalStateException("could not seat the player");
        }
        session.setVehicleStand(Optional.of(seat));
        session.sink().arm(loc.getYaw(), loc.getPitch(), true, true);
        // Make sure the client starts exactly at the centre.
        packets.sendRotation(player, loc.getYaw(), loc.getPitch());
    }

    @Override
    public void tick(CursorSession session) {
        PlayerSink sink = session.sink();
        if (sink.awaitingCorrection()) {
            return;
        }
        if (sink.currentDeviation() >= recenterDegrees) {
            int id = TELEPORT_IDS.incrementAndGet();
            sink.correctionSent(id);
            packets.sendRotationCorrection(session.player(), id, session.centerYaw(), session.centerPitch());
            session.countCorrection();
        }
    }

    @Override
    public void disengage(CursorSession session) {
        session.sink().disarm();
        session.vehicleStand().ifPresent(stand -> {
            stand.removePassenger(session.player());
            stand.remove();
        });
        session.setVehicleStand(Optional.empty());
    }

    @Override
    public boolean swallowsRotation() {
        return true;
    }
}
