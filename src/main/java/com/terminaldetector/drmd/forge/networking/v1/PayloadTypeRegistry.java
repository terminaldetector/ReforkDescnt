package com.terminaldetector.drmd.forge.networking.v1;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.BiConsumer;

import net.minecraft.network.ClientConnection;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraftforge.event.network.CustomPayloadEvent.Context;
import net.minecraftforge.network.Channel;
import net.minecraftforge.network.ChannelBuilder;
import net.minecraftforge.network.NetworkContext;
import net.minecraftforge.network.payload.PayloadProtocol;

/** Preserve the shared wire IDs, including the workshop packet used in both directions. */
public final class PayloadTypeRegistry {
    private static final Map<CustomPayload.Id<?>, Route<?>> ROUTES = new LinkedHashMap<>();
    private static final PayloadTypeRegistry C2S = new PayloadTypeRegistry(true);
    private static final PayloadTypeRegistry S2C = new PayloadTypeRegistry(false);
    private final boolean serverbound;
    private static Channel<CustomPayload> channel;

    private PayloadTypeRegistry(boolean serverbound) { this.serverbound = serverbound; }
    public static PayloadTypeRegistry playC2S() { return C2S; }
    public static PayloadTypeRegistry playS2C() { return S2C; }

    public <T extends CustomPayload> void register(CustomPayload.Id<T> id, PacketCodec<RegistryByteBuf, T> codec) {
        if (channel != null) throw new IllegalStateException("Registration after network setup: " + id);
        var route = ROUTES.computeIfAbsent(id, key -> new Route<>(id, codec));
        if (route.codec != codec || supports(id)) throw new IllegalArgumentException("Conflicting payload: " + id);
        if (serverbound) route.toServer = true;
        else route.toClient = true;
    }

    public boolean supports(CustomPayload.Id<?> id) {
        var route = ROUTES.get(id);
        return route != null && (serverbound ? route.toServer : route.toClient);
    }

    public boolean canSend(ClientConnection connection, CustomPayload.Id<?> id) {
        return connection.isOpen() && supports(id) && (connection.isLocal()
                || NetworkContext.get(connection).getRemoteChannels().contains(id.id()));
    }

    @SuppressWarnings("unchecked") // Registration pairs each typed ID with its codec above.
    public <T extends CustomPayload> void receive(CustomPayload.Id<T> id, BiConsumer<T, Context> handler) {
        if (!supports(id)) throw new IllegalArgumentException("Undeclared payload or wrong direction: " + id);
        var route = (Route<T>) ROUTES.get(id);
        if ((serverbound ? route.server : route.client) != null)
            throw new IllegalArgumentException("Duplicate receiver: " + id);
        if (serverbound) route.server = handler;
        else route.client = handler;
    }

    public void verifyReceivers() {
        ROUTES.forEach((id, route) -> {
            if (supports(id) && (serverbound ? route.server : route.client) == null)
                throw new IllegalStateException("No receiver for " + id);
        });
    }

    public static void install() {
        if (channel != null) throw new IllegalStateException("DRMD network already installed");
        C2S.verifyReceivers();
        var play = ChannelBuilder.named("drmd:play").networkProtocolVersion(FlightProtocol.VERSION).payloadChannel().play();
        ROUTES.values().forEach(route -> route.bind(play));
        channel = play.bidirectional().build();
    }

    public static Channel<CustomPayload> channel() { return channel; }

    private static final class Route<T extends CustomPayload> {
        final CustomPayload.Id<T> id;
        final PacketCodec<RegistryByteBuf, T> codec;
        boolean toServer, toClient;
        BiConsumer<T, Context> server, client;

        Route(CustomPayload.Id<T> id, PacketCodec<RegistryByteBuf, T> codec) {
            this.id = id;
            this.codec = codec;
        }

        void bind(PayloadProtocol<RegistryByteBuf, CustomPayload> play) {
            var flow = toServer && toClient ? play.bidirectional() : toServer ? play.serverbound() : play.clientbound();
            // Forge validates PLAY and direction before decoding, then queues the callback on
            // the logical game thread. Only the physical client ever installs client callbacks.
            flow.addMain(id, codec, (message, context) -> {
                if (!context.getConnection().isOpen()) return;
                var receiver = context.isServerSide() ? server : client;
                if (receiver != null) receiver.accept(message, context);
            });
        }
    }
}
