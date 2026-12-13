package com.terminaldetector.drmd.forge.networking.v1;

import java.util.function.BiConsumer;
import java.util.function.Consumer;

import net.minecraft.network.packet.CustomPayload;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.network.ServerPlayNetworkHandler;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.player.PlayerEvent;

public final class ServerPlayConnectionEvents {
    private ServerPlayConnectionEvents() {}

    @FunctionalInterface
    public interface Join {
        void connected(ServerPlayNetworkHandler handler, Consumer<CustomPayload> sender, MinecraftServer server);
    }

    @FunctionalInterface
    public interface Event<T> { void register(T listener); }

    public static final Event<Join> JOIN = listener ->
            MinecraftForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedInEvent event) -> {
                if (event.getEntity() instanceof ServerPlayerEntity player && player.networkHandler != null)
                    listener.connected(player.networkHandler, packet -> ServerPlayNetworking.send(player, packet),
                            player.getServerWorld().getServer());
            });

    public static final Event<BiConsumer<ServerPlayNetworkHandler, MinecraftServer>> DISCONNECT = listener ->
            MinecraftForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedOutEvent event) -> {
                if (event.getEntity() instanceof ServerPlayerEntity player && player.networkHandler != null)
                    listener.accept(player.networkHandler, player.getServerWorld().getServer());
            });
}
