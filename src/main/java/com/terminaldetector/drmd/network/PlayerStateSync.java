package com.terminaldetector.drmd.network;

import com.terminaldetector.drmd.forge.networking.v1.ServerPlayNetworking;
import net.minecraft.network.ClientConnection;
import net.minecraft.server.network.ServerPlayerEntity;

import java.lang.ref.WeakReference;
import java.util.Map;
import java.util.WeakHashMap;

/** Server thread only. Remember exactly what was sent, never a reference to mutable player data. */
final class PlayerStateSync {
    private static final Map<ClientConnection, PlayerStateSync> SENT = new WeakHashMap<>();
    private final WeakReference<Object> player, world;
    private int vehicle;
    private long sentAt;
    private ModNetworking.SyncPayload last;

    PlayerStateSync(Object player, Object world) {
        // Neither reference may keep the connection (the weak key) alive.
        this.player = new WeakReference<>(player);
        this.world = new WeakReference<>(world);
    }

    boolean belongsTo(Object player, Object world) {
        return this.player.get() == player && this.world.get() == world;
    }

    boolean needsUpdate(long tick, int vehicle, ModNetworking.SyncPayload state) {
        // Keep occasional predictor corrections even at constant velocity. Never throttle
        // actual changes, including a second update within the same simulation tick.
        int refresh = state.enabled() ? 10 : 20;
        return this.vehicle != vehicle || tick < sentAt || tick - sentAt >= refresh || !state.equals(last);
    }

    void sent(long tick, int vehicle, ModNetworking.SyncPayload state) {
        this.sentAt = tick;
        this.vehicle = vehicle;
        this.last = state;
    }

    static void sync(ServerPlayerEntity player, ModNetworking.SyncPayload state) {
        var connection = player.networkHandler.getConnection();
        if (!ServerPlayNetworking.canSend(player, ModNetworking.SyncPayload.ID)) {
            SENT.remove(connection);
            return;
        }
        var world = player.getServerWorld();
        long tick = world.getTime();
        var mount = player.getVehicle();
        int vehicle = mount == null ? -1 : mount.getId();
        var previous = SENT.get(connection);
        if (previous == null || !previous.belongsTo(player, world)) {
            previous = new PlayerStateSync(player, world);
            SENT.put(connection, previous);
        } else if (!previous.needsUpdate(tick, vehicle, state)) {
            return;
        }
        ServerPlayNetworking.send(player, state);
        previous.sent(tick, vehicle, state);
    }
}
