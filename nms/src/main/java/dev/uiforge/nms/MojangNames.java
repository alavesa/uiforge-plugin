package dev.uiforge.nms;

/**
 * Every Mojang-mapped server class, field and method name this module reaches through MethodHandles, in one place.
 * Paper 26.x runs on Mojang mappings, so these names are stable within a Minecraft version. All names below were
 * read from the Paper 26.3 server jar and the vanilla 26.3 client jar with {@code javap} on 2026-12-01; see
 * docs/VERSION_NOTES.md. {@link NmsAccess#probe()} resolves each of them at startup and reports the first missing one.
 */
public final class MojangNames {

    private MojangNames() {
    }

    // --- CraftBukkit bridge -------------------------------------------------------------------------------------
    public static final String CRAFT_PLAYER = "org.bukkit.craftbukkit.entity.CraftPlayer";
    public static final String CRAFT_PLAYER_GET_HANDLE = "getHandle";

    // --- Server side -----------------------------------------------------------------------------------------------
    public static final String SERVER_PLAYER = "net.minecraft.server.level.ServerPlayer";
    /** {@code public ServerGamePacketListenerImpl connection} on ServerPlayer. */
    public static final String SERVER_PLAYER_CONNECTION = "connection";
    public static final String SERVER_GAME_PACKET_LISTENER = "net.minecraft.server.network.ServerGamePacketListenerImpl";
    public static final String SERVER_COMMON_PACKET_LISTENER = "net.minecraft.server.network.ServerCommonPacketListenerImpl";
    /** {@code public final Connection connection} on ServerCommonPacketListenerImpl. */
    public static final String COMMON_LISTENER_CONNECTION = "connection";
    public static final String CONNECTION = "net.minecraft.network.Connection";
    /** {@code public Channel channel} on Connection. */
    public static final String CONNECTION_CHANNEL = "channel";
    /** Netty pipeline handler name of the Connection itself; our handler is inserted before it. */
    public static final String PIPELINE_PACKET_HANDLER = "packet_handler";

    // --- Serverbound packets we read -----------------------------------------------------------------------------
    public static final String PKT_MOVE_PLAYER = "net.minecraft.network.protocol.game.ServerboundMovePlayerPacket";
    public static final String PKT_MOVE_PLAYER_ROT = PKT_MOVE_PLAYER + "$Rot";
    public static final String PKT_MOVE_PLAYER_POS_ROT = PKT_MOVE_PLAYER + "$PosRot";
    public static final String PKT_MOVE_PLAYER_POS = PKT_MOVE_PLAYER + "$Pos";
    public static final String PKT_MOVE_PLAYER_STATUS_ONLY = PKT_MOVE_PLAYER + "$StatusOnly";
    /** Accessors on ServerboundMovePlayerPacket: {@code getYRot(float)}, {@code getXRot(float)}, {@code hasRotation()}. */
    public static final String MOVE_GET_Y_ROT = "getYRot";
    public static final String MOVE_GET_X_ROT = "getXRot";
    public static final String MOVE_HAS_ROTATION = "hasRotation";
    public static final String PKT_PLAYER_INPUT = "net.minecraft.network.protocol.game.ServerboundPlayerInputPacket";
    public static final String PKT_PUNCH = "net.minecraft.network.protocol.game.ServerboundPunchPacket";
    public static final String PKT_ATTACK = "net.minecraft.network.protocol.game.ServerboundAttackPacket";
    public static final String PKT_INTERACT = "net.minecraft.network.protocol.game.ServerboundInteractPacket";
    public static final String PKT_USE_ITEM = "net.minecraft.network.protocol.game.ServerboundUseItemPacket";
    public static final String PKT_SET_CARRIED_ITEM = "net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket";

    // --- Clientbound packets we send -----------------------------------------------------------------------------
    public static final String PKT_PLAYER_ROTATION = "net.minecraft.network.protocol.game.ClientboundPlayerRotationPacket";
    public static final String PKT_PLAYER_POSITION = "net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket";
    public static final String PKT_SET_CAMERA = "net.minecraft.network.protocol.game.ClientboundSetCameraPacket";
    public static final String PKT_SET_PASSENGERS = "net.minecraft.network.protocol.game.ClientboundSetPassengersPacket";
    public static final String POSITION_MOVE_ROTATION = "net.minecraft.world.entity.PositionMoveRotation";
    public static final String RELATIVE = "net.minecraft.world.entity.Relative";
    public static final String VEC3 = "net.minecraft.world.phys.Vec3";
    /** {@code public static final Vec3 ZERO}. */
    public static final String VEC3_ZERO = "ZERO";
    public static final String PKT_ACCEPT_TELEPORT = "net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket";
    /** {@code int id()} on the accept packet (26.3 also carries x, y, z, yRot, xRot). */
    public static final String ACCEPT_ID = "id";
    public static final String INPUT = "net.minecraft.world.entity.player.Input";
    /** Record components of Input, in constructor order. */
    public static final String[] INPUT_COMPONENTS = {"forward", "backward", "left", "right", "jump", "shift", "sprint"};
    public static final String PLAYER_INPUT_INPUT = "input";
    public static final String CRAFT_ENTITY = "org.bukkit.craftbukkit.entity.CraftEntity";
    public static final String CRAFT_ENTITY_GET_HANDLE = "getHandle";
    public static final String ENTITY = "net.minecraft.world.entity.Entity";
    public static final String PKT_BUNDLE = "net.minecraft.network.protocol.game.ClientboundBundlePacket";
    public static final String BUNDLE_SUB_PACKETS = "subPackets";
    public static final String PKT_BOSS_EVENT = "net.minecraft.network.protocol.game.ClientboundBossEventPacket";
    public static final String PKT_SET_ACTION_BAR = "net.minecraft.network.protocol.game.ClientboundSetActionBarTextPacket";
    public static final String PKT_SET_TITLE = "net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket";
    public static final String PKT_SET_SUBTITLE = "net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket";
    public static final String CONNECTION_SEND = "send";
    public static final String PACKET = "net.minecraft.network.protocol.Packet";
    /** Our handler's name in the Netty pipeline. */
    public static final String PIPELINE_OURS = "uiforge_cursor";
}
