package dev.uiforge.plugin.cursor;

import dev.uiforge.nms.PacketInterceptor;
import java.util.Optional;
import org.bukkit.Location;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Player;

/**
 * Strategy B. The client camera is pinned to an invisible stand at the player's eye position; the player (seated on
 * another stand) keeps turning client-side, and because the client's MouseHandler always rotates the local player,
 * rotation packets keep flowing (VERSION_NOTES: verified in bytecode). No correction is ever needed. Whether the
 * picture stays perfectly still and whether clicks arrive while the camera is pinned is what the Cursor Lab measures
 * (VERIFY V4, V13).
 */
public final class CameraPinLock implements CameraLock {

    private final PacketInterceptor packets;

    public CameraPinLock(PacketInterceptor packets) {
        this.packets = packets;
    }

    @Override
    public CursorSettings.Mode mode() {
        return CursorSettings.Mode.CAMERA_PIN;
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
        Location eye = player.getEyeLocation();
        ArmorStand camera = Stands.spawn(eye, player, true);
        camera.setRotation(eye.getYaw(), eye.getPitch());
        session.setCameraStand(Optional.of(camera));
        session.sink().arm(loc.getYaw(), loc.getPitch(), true, true);
        packets.sendCamera(player, camera);
    }

    @Override
    public void tick(CursorSession session) {
        // Nothing to correct: the camera is not the player.
    }

    @Override
    public void disengage(CursorSession session) {
        Player player = session.player();
        session.sink().disarm();
        if (player.isOnline()) {
            packets.sendCamera(player, player);
        }
        session.cameraStand().ifPresent(org.bukkit.entity.Entity::remove);
        session.setCameraStand(Optional.empty());
        session.vehicleStand().ifPresent(stand -> {
            stand.removePassenger(player);
            stand.remove();
        });
        session.setVehicleStand(Optional.empty());
    }

    @Override
    public boolean swallowsRotation() {
        return true;
    }
}
