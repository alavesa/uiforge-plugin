package dev.uiforge.nms;

/**
 * What the Netty handler reports, called on the NETWORK thread. Implementations must be lock-free and cheap: store
 * into atomics or volatile fields and let the main-thread tick consume them.
 */
public interface PacketSink {

    /**
     * A serverbound rotation arrived. Return true to swallow the packet (the server never sees the rotation),
     * false to let it through.
     */
    boolean onRotation(float yaw, float pitch, boolean hasPosition);

    /**
     * Movement input flags. Return true to strip the sneak (shift) flag before the server sees the packet, which
     * is what keeps a sneaking passenger from dismounting.
     */
    boolean onInput(boolean forward, boolean backward, boolean left, boolean right, boolean jump, boolean shift, boolean sprint);

    /**
     * The client acknowledged one of OUR teleport ids. Return true to swallow the packet (the server never issued
     * that id, so it must not see the acknowledgement).
     */
    boolean onAcceptTeleport(int id);

    enum BossOp { ADD, REMOVE, UPDATE }

    /** A clientbound boss bar packet with the given bar id was written. */
    void onBossBarWritten(java.util.UUID barId, BossOp op);

    void onActionBarWritten();

    void onTitleWritten();
}
