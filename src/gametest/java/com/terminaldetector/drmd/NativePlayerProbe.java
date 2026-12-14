package com.terminaldetector.drmd;

import net.minecraft.server.network.ServerPlayNetworkHandler;

/** Reflection strings are not rewritten when the test classes are remapped for Forge. */
public final class NativePlayerProbe {
    private NativePlayerProbe() {}

    public static boolean teleportPending(ServerPlayNetworkHandler handler) throws ReflectiveOperationException {
        java.lang.reflect.Field pending;
        try {
            pending = ServerPlayNetworkHandler.class.getDeclaredField("requestedTeleportPos");
        } catch (NoSuchFieldException mapped) {
            pending = ServerPlayNetworkHandler.class.getDeclaredField("awaitingPositionFromClient");
        }
        pending.setAccessible(true);
        return pending.get(handler) != null;
    }
}
