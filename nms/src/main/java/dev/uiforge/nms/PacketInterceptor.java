package dev.uiforge.nms;

import io.netty.channel.Channel;
import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPromise;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.Set;
import java.util.UUID;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;

/**
 * The packet layer of the cursor engine (docs/adr/0002-nms-access.md). One {@link ChannelDuplexHandler} per player,
 * inserted before {@code packet_handler}: inbound it reads rotation, input and teleport acknowledgements at the
 * earliest possible point (before the server applies them); outbound it watches boss bar, action bar and title
 * packets for conflict handling. Everything is reached through MethodHandles bound once in the constructor.
 */
public final class PacketInterceptor {

    /** Id range for our rotation corrections; the server's own teleport ids count up from 1. */
    public static final int TELEPORT_ID_BASE = 0x4000000;

    private final MethodHandles.Lookup lookup = MethodHandles.publicLookup();
    private final Class<?> craftPlayer;
    private final MethodHandle craftPlayerHandle;
    private final MethodHandle craftEntityHandle;
    private final MethodHandle playerConnection;
    private final MethodHandle listenerConnection;
    private final MethodHandle connectionChannel;
    private final MethodHandle connectionSend;
    private final Class<?> movePacket;
    private final MethodHandle moveYaw;
    private final MethodHandle movePitch;
    private final MethodHandle moveHasRotation;
    private final MethodHandle moveHasPosition;
    private final Class<?> inputPacket;
    private final MethodHandle inputPacketInput;
    private final MethodHandle inputPacketNew;
    private final MethodHandle[] inputComponents = new MethodHandle[7];
    private final MethodHandle inputNew;
    private final Class<?> acceptPacket;
    private final MethodHandle acceptId;
    private final MethodHandle rotationPacketNew;
    private final MethodHandle positionPacketNew;
    private final MethodHandle pmrNew;
    private final Object vec3Zero;
    private final Set<Object> relativePositionFlags;
    private final MethodHandle cameraPacketNew;
    private final Class<?> bundlePacket;
    private final MethodHandle bundleSubPackets;
    private final Class<?> bossEventPacket;
    private final MethodHandle bossEventId;
    private final MethodHandle bossEventOperation;
    private final Class<?> bossAddOperation;
    private final Object bossRemoveOperation;
    private final Class<?> actionBarPacket;
    private final Class<?> titlePacket;
    private final Class<?> subtitlePacket;

    public PacketInterceptor(ClassLoader loader) throws ReflectiveOperationException {
        craftPlayer = Class.forName(MojangNames.CRAFT_PLAYER, false, loader);
        Class<?> serverPlayer = Class.forName(MojangNames.SERVER_PLAYER, false, loader);
        Class<?> craftEntity = Class.forName(MojangNames.CRAFT_ENTITY, false, loader);
        Class<?> entity = Class.forName(MojangNames.ENTITY, false, loader);
        Class<?> gameListener = Class.forName(MojangNames.SERVER_GAME_PACKET_LISTENER, false, loader);
        Class<?> commonListener = Class.forName(MojangNames.SERVER_COMMON_PACKET_LISTENER, false, loader);
        Class<?> connection = Class.forName(MojangNames.CONNECTION, false, loader);
        Class<?> packet = Class.forName(MojangNames.PACKET, false, loader);
        craftPlayerHandle = lookup.findVirtual(craftPlayer, MojangNames.CRAFT_PLAYER_GET_HANDLE, MethodType.methodType(serverPlayer));
        craftEntityHandle = lookup.findVirtual(craftEntity, MojangNames.CRAFT_ENTITY_GET_HANDLE, MethodType.methodType(entity));
        playerConnection = lookup.findGetter(serverPlayer, MojangNames.SERVER_PLAYER_CONNECTION, gameListener);
        listenerConnection = lookup.findGetter(commonListener, MojangNames.COMMON_LISTENER_CONNECTION, connection);
        connectionChannel = lookup.findGetter(connection, MojangNames.CONNECTION_CHANNEL, Channel.class);
        connectionSend = lookup.findVirtual(connection, MojangNames.CONNECTION_SEND, MethodType.methodType(void.class, packet));

        movePacket = Class.forName(MojangNames.PKT_MOVE_PLAYER, false, loader);
        moveYaw = lookup.findVirtual(movePacket, MojangNames.MOVE_GET_Y_ROT, MethodType.methodType(float.class, float.class));
        movePitch = lookup.findVirtual(movePacket, MojangNames.MOVE_GET_X_ROT, MethodType.methodType(float.class, float.class));
        moveHasRotation = lookup.findVirtual(movePacket, MojangNames.MOVE_HAS_ROTATION, MethodType.methodType(boolean.class));
        moveHasPosition = lookup.findVirtual(movePacket, "hasPosition", MethodType.methodType(boolean.class));

        Class<?> input = Class.forName(MojangNames.INPUT, false, loader);
        inputPacket = Class.forName(MojangNames.PKT_PLAYER_INPUT, false, loader);
        inputPacketInput = lookup.findVirtual(inputPacket, MojangNames.PLAYER_INPUT_INPUT, MethodType.methodType(input));
        inputPacketNew = lookup.findConstructor(inputPacket, MethodType.methodType(void.class, input));
        for (int i = 0; i < 7; i++) {
            inputComponents[i] = lookup.findVirtual(input, MojangNames.INPUT_COMPONENTS[i], MethodType.methodType(boolean.class));
        }
        inputNew = lookup.findConstructor(input, MethodType.methodType(void.class, boolean.class, boolean.class, boolean.class,
                boolean.class, boolean.class, boolean.class, boolean.class));

        acceptPacket = Class.forName(MojangNames.PKT_ACCEPT_TELEPORT, false, loader);
        acceptId = lookup.findVirtual(acceptPacket, MojangNames.ACCEPT_ID, MethodType.methodType(int.class));

        Class<?> rotationPacket = Class.forName(MojangNames.PKT_PLAYER_ROTATION, false, loader);
        rotationPacketNew = lookup.findConstructor(rotationPacket,
                MethodType.methodType(void.class, float.class, boolean.class, float.class, boolean.class));
        Class<?> positionPacket = Class.forName(MojangNames.PKT_PLAYER_POSITION, false, loader);
        Class<?> pmr = Class.forName(MojangNames.POSITION_MOVE_ROTATION, false, loader);
        Class<?> vec3 = Class.forName(MojangNames.VEC3, false, loader);
        Class<?> relative = Class.forName(MojangNames.RELATIVE, false, loader);
        positionPacketNew = lookup.findConstructor(positionPacket, MethodType.methodType(void.class, int.class, pmr, Set.class));
        pmrNew = lookup.findConstructor(pmr, MethodType.methodType(void.class, vec3, vec3, float.class, float.class));
        try {
            vec3Zero = lookup.findStaticGetter(vec3, MojangNames.VEC3_ZERO, vec3).invoke();
            Set<Object> flags = new java.util.HashSet<>();
            for (String name : new String[] {"X", "Y", "Z", "DELTA_X", "DELTA_Y", "DELTA_Z"}) {
                flags.add(lookup.findStaticGetter(relative, name, relative).invoke());
            }
            relativePositionFlags = Set.copyOf(flags);
        } catch (Throwable t) {
            throw new ReflectiveOperationException("static constants unreadable", t);
        }

        Class<?> cameraPacket = Class.forName(MojangNames.PKT_SET_CAMERA, false, loader);
        cameraPacketNew = lookup.findConstructor(cameraPacket, MethodType.methodType(void.class, entity));

        bundlePacket = Class.forName(MojangNames.PKT_BUNDLE, false, loader);
        bundleSubPackets = lookup.findVirtual(bundlePacket, MojangNames.BUNDLE_SUB_PACKETS, MethodType.methodType(Iterable.class));
        bossEventPacket = Class.forName(MojangNames.PKT_BOSS_EVENT, false, loader);
        bossEventId = bossIdHandle(bossEventPacket);
        java.lang.reflect.Field operation = bossEventPacket.getDeclaredField("operation");
        operation.setAccessible(true);
        bossEventOperation = MethodHandles.lookup().unreflectGetter(operation);
        bossAddOperation = Class.forName(MojangNames.PKT_BOSS_EVENT + "$AddOperation", false, loader);
        java.lang.reflect.Field remove = bossEventPacket.getDeclaredField("REMOVE_OPERATION");
        remove.setAccessible(true);
        bossRemoveOperation = remove.get(null);
        actionBarPacket = Class.forName(MojangNames.PKT_SET_ACTION_BAR, false, loader);
        titlePacket = Class.forName(MojangNames.PKT_SET_TITLE, false, loader);
        subtitlePacket = Class.forName(MojangNames.PKT_SET_SUBTITLE, false, loader);
    }

    /** The boss event packet keeps its UUID in a private field named {@code id}; read it through a private lookup. */
    private static MethodHandle bossIdHandle(Class<?> bossEventPacket) throws ReflectiveOperationException {
        java.lang.reflect.Field f = bossEventPacket.getDeclaredField("id");
        f.setAccessible(true);
        return MethodHandles.lookup().unreflectGetter(f);
    }

    // --- channel access --------------------------------------------------------------------------------------------

    private Object connection(Player player) throws Throwable {
        Object serverPlayer = craftPlayerHandle.invoke(craftPlayer.cast(player));
        Object listener = playerConnection.invoke(serverPlayer);
        return listenerConnection.invoke(listener);
    }

    public Channel channel(Player player) {
        try {
            return (Channel) connectionChannel.invoke(connection(player));
        } catch (Throwable t) {
            throw new IllegalStateException("cannot reach the player's channel", t);
        }
    }

    /** Installs the handler for a player (idempotent). */
    public void attach(Player player, PacketSink sink) {
        Channel channel = channel(player);
        if (channel.pipeline().get(MojangNames.PIPELINE_OURS) != null) {
            ((Handler) channel.pipeline().get(MojangNames.PIPELINE_OURS)).sink = sink;
            return;
        }
        Handler handler = new Handler(sink);
        channel.eventLoop().execute(() -> {
            if (channel.pipeline().get(MojangNames.PIPELINE_OURS) == null
                    && channel.pipeline().get(MojangNames.PIPELINE_PACKET_HANDLER) != null) {
                channel.pipeline().addBefore(MojangNames.PIPELINE_PACKET_HANDLER, MojangNames.PIPELINE_OURS, handler);
            }
        });
    }

    public void detach(Player player) {
        Channel channel;
        try {
            channel = channel(player);
        } catch (IllegalStateException e) {
            return;
        }
        channel.eventLoop().execute(() -> {
            if (channel.pipeline().get(MojangNames.PIPELINE_OURS) != null) {
                channel.pipeline().remove(MojangNames.PIPELINE_OURS);
            }
        });
    }

    public boolean isAttached(Player player) {
        try {
            return channel(player).pipeline().get(MojangNames.PIPELINE_OURS) != null;
        } catch (IllegalStateException e) {
            return false;
        }
    }

    // --- packets we send -------------------------------------------------------------------------------------------

    /** Absolute rotation without a teleport handshake. */
    public void sendRotation(Player player, float yaw, float pitch) {
        try {
            Object packet = rotationPacketNew.invoke(yaw, false, pitch, false);
            connectionSend.invoke(connection(player), packet);
        } catch (Throwable t) {
            throw new IllegalStateException("sendRotation failed", t);
        }
    }

    /**
     * Rotation correction with a teleport id: position and velocity stay (relative flags, zero deltas), rotation is
     * set absolutely. The client answers with AcceptTeleportation(id), which the handler reports and swallows.
     */
    public void sendRotationCorrection(Player player, int teleportId, float yaw, float pitch) {
        try {
            Object change = pmrNew.invoke(vec3Zero, vec3Zero, yaw, pitch);
            Object packet = positionPacketNew.invoke(teleportId, change, relativePositionFlags);
            connectionSend.invoke(connection(player), packet);
        } catch (Throwable t) {
            throw new IllegalStateException("sendRotationCorrection failed", t);
        }
    }

    /** Pins (or with the player itself, releases) the client camera. */
    public void sendCamera(Player player, Entity target) {
        try {
            Object handle = craftEntityHandle.invoke(target);
            Object packet = cameraPacketNew.invoke(handle);
            connectionSend.invoke(connection(player), packet);
        } catch (Throwable t) {
            throw new IllegalStateException("sendCamera failed", t);
        }
    }

    // --- the handler -----------------------------------------------------------------------------------------------

    private final class Handler extends ChannelDuplexHandler {
        volatile PacketSink sink;

        Handler(PacketSink sink) {
            this.sink = sink;
        }

        @Override
        public void channelRead(ChannelHandlerContext ctx, Object msg) throws Exception {
            PacketSink s = sink;
            try {
                if (movePacket.isInstance(msg)) {
                    boolean hasRotation = (boolean) moveHasRotation.invoke(msg);
                    if (hasRotation) {
                        float yaw = (float) moveYaw.invoke(msg, 0f);
                        float pitch = (float) movePitch.invoke(msg, 0f);
                        boolean hasPosition = (boolean) moveHasPosition.invoke(msg);
                        if (s.onRotation(yaw, pitch, hasPosition)) {
                            return;
                        }
                    }
                } else if (inputPacket.isInstance(msg)) {
                    Object input = inputPacketInput.invoke(msg);
                    boolean[] f = new boolean[7];
                    for (int i = 0; i < 7; i++) {
                        f[i] = (boolean) inputComponents[i].invoke(input);
                    }
                    if (s.onInput(f[0], f[1], f[2], f[3], f[4], f[5], f[6]) && f[5]) {
                        Object stripped = inputNew.invoke(f[0], f[1], f[2], f[3], f[4], false, f[6]);
                        ctx.fireChannelRead(inputPacketNew.invoke(stripped));
                        return;
                    }
                } else if (acceptPacket.isInstance(msg)) {
                    int id = (int) acceptId.invoke(msg);
                    if (id >= TELEPORT_ID_BASE && s.onAcceptTeleport(id)) {
                        return;
                    }
                }
            } catch (Throwable t) {
                // Never let a reflection problem break the connection: pass the packet on.
                if (t instanceof Error e) {
                    throw e;
                }
            }
            ctx.fireChannelRead(msg);
        }

        @Override
        public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise) throws Exception {
            try {
                watch(msg);
            } catch (Throwable t) {
                if (t instanceof Error e) {
                    throw e;
                }
            }
            ctx.write(msg, promise);
        }

        private void watch(Object msg) throws Throwable {
            PacketSink s = sink;
            if (bundlePacket.isInstance(msg)) {
                Iterable<?> subs = (Iterable<?>) bundleSubPackets.invoke(msg);
                for (Object sub : subs) {
                    watch(sub);
                }
            } else if (bossEventPacket.isInstance(msg)) {
                UUID id = (UUID) bossEventId.invoke(msg);
                Object op = bossEventOperation.invoke(msg);
                if (bossAddOperation.isInstance(op)) {
                    s.onBossBarWritten(id, PacketSink.BossOp.ADD);
                } else if (op == bossRemoveOperation) {
                    s.onBossBarWritten(id, PacketSink.BossOp.REMOVE);
                } else {
                    s.onBossBarWritten(id, PacketSink.BossOp.UPDATE);
                }
            } else if (actionBarPacket.isInstance(msg)) {
                s.onActionBarWritten();
            } else if (titlePacket.isInstance(msg) || subtitlePacket.isInstance(msg)) {
                s.onTitleWritten();
            }
        }
    }
}
