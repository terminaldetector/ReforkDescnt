package com.terminaldetector.drmd.forge.client.networking.v1;

import java.util.function.BiConsumer;
import java.util.function.Consumer;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayNetworkHandler;
import net.minecraft.network.packet.CustomPayload;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.common.MinecraftForge;

public final class ClientPlayConnectionEvents {
    private ClientPlayConnectionEvents() {}

    @FunctionalInterface
    public interface Join {
        void connected(ClientPlayNetworkHandler handler, Consumer<CustomPayload> sender, MinecraftClient client);
    }

    @FunctionalInterface
    public interface Event<T> { void register(T listener); }

    public static final Event<Join> JOIN = listener ->
            MinecraftForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingIn event) ->
                    listener.connected(event.getPlayer().networkHandler, ClientPlayNetworking::send,
                            MinecraftClient.getInstance()));

    public static final Event<BiConsumer<ClientPlayNetworkHandler, MinecraftClient>> DISCONNECT = listener ->
            MinecraftForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> {
                // Forge may also fire this before an integrated server starts, without a player.
                if (event.getPlayer() != null)
                    listener.accept(event.getPlayer().networkHandler, MinecraftClient.getInstance());
            });
}
