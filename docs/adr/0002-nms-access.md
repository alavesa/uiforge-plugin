# ADR 0002: Server internals through MethodHandles, no paperweight, no packet library

## Context
Strategy A (Recenter) needs the player's rotation packet before the server applies it, and must send rotation
corrections and watch outbound HUD packets. Paper has no public packet events. Options: (a) PacketEvents or
ProtocolLib as a soft dependency, (b) paperweight-userdev with compile-time Mojang-mapped server classes,
(c) a tiny Netty injector that touches server classes by name through `java.lang.invoke`.

## Decision
(c). Paper 26.x runs on Mojang mappings, so class, field and method names are stable within a Minecraft version.
`nms/MojangNames` lists every name we touch (all read from the 26.3 jars with javap), `NmsAccess.probe()` resolves
them once at startup, and the cursor engine degrades to `SLOT_GRID` if anything is missing. The injector adds one
`ChannelDuplexHandler` before `packet_handler` for players in a cursor session only, and removes it when the
session ends. Hot-path reads (`getYRot`, `getXRot`, `hasRotation`) are pre-bound `MethodHandle`s invoked with
`invokeExact`, which the JIT inlines; no reflection per packet.

## Consequences
- No external plugin required, no softdepend ordering problems, no download at boot.
- No compile-time safety for server internals; the probe plus an integration test on the run-paper server replace it.
- Each new Minecraft version needs a `MojangNames` review (expected: minutes, since names are listed in one file).
- Netty classes come from the server; we compile against the same version from Maven Central as `compileOnly`.
