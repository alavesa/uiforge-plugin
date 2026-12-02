package dev.uiforge.plugin.cursor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.uiforge.nms.PacketSink;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PlayerSinkTest {

    @Test
    void unarmedSinkPassesEverythingThrough() {
        PlayerSink sink = new PlayerSink();
        assertFalse(sink.onRotation(10, 5, false));
        assertFalse(sink.onInput(false, false, false, false, false, true, false));
        assertFalse(sink.onAcceptTeleport(123));
        assertEquals(0, sink.drainYaw());
    }

    @Test
    void accumulatesDeltasRelativeToTheLastPacketAndWraps() {
        PlayerSink sink = new PlayerSink();
        sink.arm(170, 0, true, true);
        assertTrue(sink.onRotation(175, 2, false), "swallowed");
        assertTrue(sink.onRotation(-179, 3, false), "wrapped past 180");
        assertEquals(11, sink.drainYaw(), 1e-6, "170 -> 175 -> -179 is +5 then +6");
        assertEquals(3, sink.drainPitch(), 1e-6);
        assertEquals(0, sink.drainYaw(), 1e-9, "drained");
        assertEquals(2, sink.rotationPackets());
        assertEquals(11, sink.currentDeviation(), 1e-6);
        assertEquals(11, sink.maxDeviation(), 1e-6);
    }

    @Test
    void correctionHandshakeKeepsDeltasExact() {
        PlayerSink sink = new PlayerSink();
        sink.arm(0, 0, true, true);
        sink.onRotation(6, 0, false);          // drift 6 deg -> engine decides to correct
        sink.correctionSent(0x4000001);
        sink.onRotation(7, 0, false);          // packet sent by the client BEFORE applying the correction
        assertEquals(7, sink.drainYaw(), 1e-6, "pre-correction packets are relative to the last one");
        assertTrue(sink.onAcceptTeleport(0x4000001), "our id: swallowed");
        assertFalse(sink.awaitingCorrection());
        sink.onRotation(1, 0, false);          // first post-correction packet: 1 degree of new mouse movement
        assertEquals(1, sink.drainYaw(), 1e-6, "post-correction packets are relative to the centre");
        assertEquals(1, sink.acceptCount());
        assertFalse(sink.onAcceptTeleport(42), "unknown ids pass through");
    }

    @Test
    void sneakIsReadAndStripped() {
        PlayerSink sink = new PlayerSink();
        sink.arm(0, 0, true, true);
        assertTrue(sink.onInput(true, false, false, false, false, true, false));
        assertTrue(sink.sneaking());
        assertTrue(sink.onInput(true, false, false, false, false, false, false));
        assertFalse(sink.sneaking());
        sink.disarm();
        assertFalse(sink.onInput(false, false, false, false, false, true, false));
    }

    @Test
    void foreignBossBarsAboveOursAreCounted() {
        PlayerSink sink = new PlayerSink();
        UUID theirs1 = UUID.randomUUID();
        UUID ours = UUID.randomUUID();
        UUID theirs2 = UUID.randomUUID();
        sink.onBossBarWritten(theirs1, PacketSink.BossOp.ADD);
        sink.expectOwnBossBarAdd();
        sink.onBossBarWritten(ours, PacketSink.BossOp.ADD);
        sink.onBossBarWritten(theirs2, PacketSink.BossOp.ADD);
        assertEquals(1, sink.foreignBossBarsAbove(), "only bars added before ours push ours down");
        sink.onBossBarWritten(theirs1, PacketSink.BossOp.REMOVE);
        assertEquals(0, sink.foreignBossBarsAbove());
        sink.onBossBarWritten(ours, PacketSink.BossOp.UPDATE);
        assertEquals(0, sink.foreignBossBarsAbove(), "updates do not reorder");
        sink.onBossBarWritten(ours, PacketSink.BossOp.REMOVE);
        assertEquals(1, sink.foreignBossBarsAbove(), "with no bar of ours, every bar counts as above");
    }

    @Test
    void actionBarAndTitleForeignDetection() {
        PlayerSink sink = new PlayerSink();
        sink.expectOwnActionBar();
        sink.onActionBarWritten();
        assertFalse(sink.actionBarForeignWithin(1_000_000_000L), "our own write");
        sink.onActionBarWritten();
        assertTrue(sink.actionBarForeignWithin(1_000_000_000L), "unexpected write is foreign");
        sink.onTitleWritten();
        assertTrue(sink.titleForeignWithin(1_000_000_000L));
    }
}
