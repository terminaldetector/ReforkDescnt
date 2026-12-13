package com.terminaldetector.drmd.forge.client.networking.v1;

import com.terminaldetector.drmd.forge.networking.v1.PayloadTypeRegistry;
import java.util.function.BiConsumer;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.network.packet.CustomPayload;

public final class ClientPlayNetworking {
    private ClientPlayNetworking() {}

    public record Context(MinecraftClient client, ClientPlayerEntity player) {}

    public static <T extends CustomPayload> void registerGlobalReceiver(CustomPayload.Id<T> id,
                                                                      BiConsumer<T, Context> receiver) {
        PayloadTypeRegistry.playS2C().receive(id, (message, context) -> {
            var client = MinecraftClient.getInstance();
            var handler = client.getNetworkHandler();
            if (handler != null && handler.getConnection() == context.getConnection())
                receiver.accept(message, new Context(client, client.player));
        });
    }

    public static boolean canSend(CustomPayload.Id<?> id) {
        var handler = MinecraftClient.getInstance().getNetworkHandler();
        return handler != null && PayloadTypeRegistry.playC2S().canSend(handler.getConnection(), id);
    }

    public static void send(CustomPayload message) {
        if (canSend(message.getId()))
            PayloadTypeRegistry.channel().send(message, MinecraftClient.getInstance().getNetworkHandler().getConnection());
    }
}
