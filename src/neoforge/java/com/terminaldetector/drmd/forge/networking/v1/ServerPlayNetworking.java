package com.terminaldetector.drmd.forge.networking.v1;

import java.util.function.BiConsumer;

import net.minecraft.network.packet.CustomPayload;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.neoforged.neoforge.network.PacketDistributor;

public final class ServerPlayNetworking {
    private ServerPlayNetworking() {}

    public record Context(ServerPlayerEntity player) {
        public MinecraftServer server() { return player.getServerWorld().getServer(); }
    }

    public static <T extends CustomPayload> void registerGlobalReceiver(CustomPayload.Id<T> id,
                                                                      BiConsumer<T, Context> receiver) {
        PayloadTypeRegistry.playC2S().receive(id, (message, context) -> {
            if (context.player() instanceof ServerPlayerEntity player
                    && player.networkHandler != null && player.networkHandler.player == player && !player.isRemoved()
                    && player.networkHandler == context.connection().getPacketListener())
                receiver.accept(message, new Context(player));
        });
    }

    public static boolean canSend(ServerPlayerEntity player, CustomPayload.Id<?> id) {
        return player.networkHandler != null
                && PayloadTypeRegistry.playS2C().canSend(player.networkHandler.getConnection(), id);
    }

    public static void send(ServerPlayerEntity player, CustomPayload message) {
        if (canSend(player, message.getId()))
            PacketDistributor.sendToPlayer(player, message);
    }
}
