package dev.uiforge.nms;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Resolves the server internals listed in {@link MojangNames} once, at plugin start, and reports what is missing.
 *
 * <p>Later phases add the actual Netty injector and packet constructors on top of this class. Phase 0 ships the
 * probe so the plugin can already tell, on an unexpected Paper build, whether the NMS-backed cursor strategies
 * ({@code RECENTER}, {@code CAMERA_PIN}) are available or whether it must fall back to {@code SLOT_GRID}.</p>
 */
public final class NmsAccess {

    /** Outcome of {@link #probe()}: either every name resolved, or the list of problems. */
    public record Probe(boolean available, List<String> problems) {
        public Probe {
            problems = List.copyOf(problems);
        }
    }

    private final ClassLoader loader;

    public NmsAccess(ClassLoader loader) {
        this.loader = loader;
    }

    /** Resolves every class, field and method we rely on. Never throws; the result lists each failure. */
    public Probe probe() {
        List<String> problems = new ArrayList<>();
        MethodHandles.Lookup lookup = MethodHandles.publicLookup();

        Optional<Class<?>> craftPlayer = cls(MojangNames.CRAFT_PLAYER, problems);
        Optional<Class<?>> serverPlayer = cls(MojangNames.SERVER_PLAYER, problems);
        Optional<Class<?>> gameListener = cls(MojangNames.SERVER_GAME_PACKET_LISTENER, problems);
        Optional<Class<?>> commonListener = cls(MojangNames.SERVER_COMMON_PACKET_LISTENER, problems);
        Optional<Class<?>> connection = cls(MojangNames.CONNECTION, problems);
        Optional<Class<?>> channel = cls("io.netty.channel.Channel", problems);

        if (craftPlayer.isPresent() && serverPlayer.isPresent()) {
            method(lookup, craftPlayer.get(), MojangNames.CRAFT_PLAYER_GET_HANDLE,
                    MethodType.methodType(serverPlayer.get()), problems);
        }
        if (serverPlayer.isPresent() && gameListener.isPresent()) {
            field(lookup, serverPlayer.get(), MojangNames.SERVER_PLAYER_CONNECTION, gameListener.get(), problems);
        }
        if (commonListener.isPresent() && connection.isPresent()) {
            field(lookup, commonListener.get(), MojangNames.COMMON_LISTENER_CONNECTION, connection.get(), problems);
        }
        if (connection.isPresent() && channel.isPresent()) {
            field(lookup, connection.get(), MojangNames.CONNECTION_CHANNEL, channel.get(), problems);
        }

        Optional<Class<?>> move = cls(MojangNames.PKT_MOVE_PLAYER, problems);
        if (move.isPresent()) {
            method(lookup, move.get(), MojangNames.MOVE_GET_Y_ROT, MethodType.methodType(float.class, float.class), problems);
            method(lookup, move.get(), MojangNames.MOVE_GET_X_ROT, MethodType.methodType(float.class, float.class), problems);
            method(lookup, move.get(), MojangNames.MOVE_HAS_ROTATION, MethodType.methodType(boolean.class), problems);
        }
        for (String name : new String[] {
                MojangNames.PKT_MOVE_PLAYER_ROT, MojangNames.PKT_MOVE_PLAYER_POS_ROT, MojangNames.PKT_MOVE_PLAYER_POS,
                MojangNames.PKT_MOVE_PLAYER_STATUS_ONLY, MojangNames.PKT_PLAYER_INPUT, MojangNames.PKT_PUNCH,
                MojangNames.PKT_ATTACK, MojangNames.PKT_INTERACT, MojangNames.PKT_USE_ITEM,
                MojangNames.PKT_SET_CARRIED_ITEM, MojangNames.PKT_PLAYER_ROTATION, MojangNames.PKT_PLAYER_POSITION,
                MojangNames.PKT_SET_CAMERA, MojangNames.PKT_SET_PASSENGERS, MojangNames.POSITION_MOVE_ROTATION,
                MojangNames.RELATIVE, MojangNames.VEC3, MojangNames.PKT_ACCEPT_TELEPORT, MojangNames.INPUT,
                MojangNames.CRAFT_ENTITY, MojangNames.PKT_BUNDLE, MojangNames.PKT_BOSS_EVENT, MojangNames.PKT_SET_ACTION_BAR,
                MojangNames.PKT_SET_TITLE, MojangNames.PKT_SET_SUBTITLE }) {
            cls(name, problems);
        }
        if (problems.isEmpty()) {
            // The interceptor binds every handle it needs; constructing it is the real test.
            try {
                new PacketInterceptor(loader);
            } catch (ReflectiveOperationException | RuntimeException e) {
                problems.add("packet interceptor: " + e);
            }
        }
        Optional<Class<?>> rotation = cls(MojangNames.PKT_PLAYER_ROTATION, problems);
        rotation.ifPresent(c -> constructor(lookup, c,
                MethodType.methodType(void.class, float.class, boolean.class, float.class, boolean.class), problems));

        return new Probe(problems.isEmpty(), problems);
    }

    private Optional<Class<?>> cls(String name, List<String> problems) {
        try {
            return Optional.of(Class.forName(name, false, loader));
        } catch (ClassNotFoundException e) {
            problems.add("class not found: " + name);
            return Optional.empty();
        }
    }

    private static Optional<MethodHandle> method(MethodHandles.Lookup lookup, Class<?> owner, String name,
                                                 MethodType type, List<String> problems) {
        try {
            return Optional.of(lookup.findVirtual(owner, name, type));
        } catch (NoSuchMethodException | IllegalAccessException e) {
            problems.add("method not found: " + owner.getName() + "#" + name + type);
            return Optional.empty();
        }
    }

    private static Optional<MethodHandle> field(MethodHandles.Lookup lookup, Class<?> owner, String name,
                                                Class<?> type, List<String> problems) {
        try {
            return Optional.of(lookup.findGetter(owner, name, type));
        } catch (NoSuchFieldException | IllegalAccessException e) {
            problems.add("field not found: " + owner.getName() + "." + name + " : " + type.getName());
            return Optional.empty();
        }
    }

    private static Optional<MethodHandle> constructor(MethodHandles.Lookup lookup, Class<?> owner, MethodType type,
                                                      List<String> problems) {
        try {
            return Optional.of(lookup.findConstructor(owner, type));
        } catch (NoSuchMethodException | IllegalAccessException e) {
            problems.add("constructor not found: " + owner.getName() + type);
            return Optional.empty();
        }
    }
}
