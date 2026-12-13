package com.terminaldetector.drmd.network;

import com.terminaldetector.drmd.world.event.WorldEventState;
import com.terminaldetector.drmd.forge.entity.event.v1.ServerEntityWorldChangeEvents;
import com.terminaldetector.drmd.forge.event.lifecycle.v1.ServerTickEvents;
import com.terminaldetector.drmd.forge.networking.v1.PayloadTypeRegistry;
import com.terminaldetector.drmd.forge.networking.v1.ServerPlayConnectionEvents;
import com.terminaldetector.drmd.forge.networking.v1.ServerPlayNetworking;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;

/** The map receives small historical markers; it does not replay deformation on receipt. */
public final class TerrainImpactSync {
    private static final int MAP_MARKERS = 16;
    private static final Set<ServerWorld> DIRTY = Collections.newSetFromMap(new WeakHashMap<>());
    private TerrainImpactSync() {}

    public record Marker(long id, BlockPos contact) {}
    public record Snapshot(Identifier world, List<Marker> markers) implements CustomPayload {
        public static final Id<Snapshot> ID = new Id<>(Identifier.of("drmd", "terrain_impacts"));
        public static final PacketCodec<RegistryByteBuf, Snapshot> CODEC = PacketCodec.of((payload, buf) -> {
            buf.writeIdentifier(payload.world);
            buf.writeVarInt(payload.markers.size());
            for (var marker : payload.markers) {
                buf.writeVarLong(marker.id());
                var pos = marker.contact();
                buf.writeInt(pos.getX()); buf.writeInt(pos.getY()); buf.writeInt(pos.getZ());
            }
        }, buf -> {
            var dimension = buf.readIdentifier();
            int count = buf.readVarInt();
            if (count < 0 || count > MAP_MARKERS) throw new IllegalArgumentException("Invalid impact marker count");
            var list = new ArrayList<Marker>(count);
            for (int i = 0; i < count; i++) {
                list.add(new Marker(buf.readVarLong(), new BlockPos(buf.readInt(), buf.readInt(), buf.readInt())));
            }
            return new Snapshot(dimension, List.copyOf(list));
        });

        @Override public Id<? extends CustomPayload> getId() { return ID; }
    }

    public static Snapshot snapshot(ServerWorld world) {
        var history = WorldEventState.get(world).recentImpacts();
        var rows = history.subList(Math.max(0, history.size() - MAP_MARKERS), history.size());
        var markers = rows.stream().map(row -> new Marker(row.id(), row.changed().getFirst())).toList();
        return new Snapshot(world.getRegistryKey().getValue(), markers);
    }

    public static void changed(ServerWorld world) { DIRTY.add(world); }

    public static void register() {
        PayloadTypeRegistry.playS2C().register(Snapshot.ID, Snapshot.CODEC);
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> send(handler.player));
        ServerEntityWorldChangeEvents.AFTER_PLAYER_CHANGE_WORLD.register((player, before, after) -> send(player));
        ServerTickEvents.END_WORLD_TICK.register(world -> {
            if (world.getTime() % 10 != 0 || !DIRTY.remove(world) || world.getPlayers().isEmpty()) return;
            var payload = snapshot(world);
            for (var player : world.getPlayers()) {
                if (ServerPlayNetworking.canSend(player, Snapshot.ID)) ServerPlayNetworking.send(player, payload);
            }
        });
    }

    private static void send(ServerPlayerEntity player) {
        if (ServerPlayNetworking.canSend(player, Snapshot.ID)) ServerPlayNetworking.send(player, snapshot(player.getServerWorld()));
    }
}
