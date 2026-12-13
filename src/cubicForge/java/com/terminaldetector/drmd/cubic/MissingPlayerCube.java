package com.terminaldetector.drmd.cubic;

import dev.fallingcloud.bettercubicchunks.core.CubePos;
import dev.fallingcloud.bettercubicchunks.core.CubicDimensions;
import dev.fallingcloud.bettercubicchunks.server.ICubicServerLevel;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

import java.util.WeakHashMap;

/** Request another transmission, never a new subscription, ticket or block read. */
record MissingPlayerCube(long key) implements CustomPacketPayload {
    static final Type<MissingPlayerCube> ID = new Type<>(ResourceLocation.fromNamespaceAndPath("drmd", "missing_player_cube"));
    static final StreamCodec<RegistryFriendlyByteBuf, MissingPlayerCube> CODEC =
            StreamCodec.of((buf, packet) -> buf.writeLong(packet.key), buf -> new MissingPlayerCube(buf.readLong()));
    private static final WeakHashMap<ServerPlayer, Long> nextRetry = new WeakHashMap<>();

    @Override public Type<MissingPlayerCube> type() { return ID; }

    // Forge dispatches on the world thread. The client may lead by a few predicted ticks.
    void handle(ServerPlayer player) {
        var level = player.serverLevel();
        if (!CubicDimensions.isCubic(level) || player.isSpectator()) return;
        long tick = level.getGameTime();
        if (tick < nextRetry.getOrDefault(player, Long.MIN_VALUE)) return;
        long centre = CubePos.ofBlock(player.getBlockX(), player.getBlockY(), player.getBlockZ());
        if (CubePos.chebyshevDistance(centre, key) > 3) return;
        nextRetry.put(player, tick + 20);
        var cubic = ((ICubicServerLevel) level).bcc$cubic();
        var sender = cubic == null ? null : cubic.sender(player);
        // BCC only requeues previously sent cubes still in this player's wanted set.
        if (sender != null) sender.onCubeRewritten(key);
    }
}
