package com.terminaldetector.drmd.forge.networking.v1;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.BiConsumer;

import net.minecraft.network.ClientConnection;
import net.minecraft.network.NetworkPhase;
import net.minecraft.network.NetworkSide;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.HandlerThread;
import net.neoforged.neoforge.network.registration.NetworkRegistry;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/** Preserve the shared wire IDs, including the workshop packet used in both directions. */
public final class PayloadTypeRegistry {
    private static final Map<CustomPayload.Id<?>, Route<?>> ROUTES = new LinkedHashMap<>();
    private static final PayloadTypeRegistry C2S = new PayloadTypeRegistry(true);
    private static final PayloadTypeRegistry S2C = new PayloadTypeRegistry(false);
    private final boolean serverbound;
    private static boolean installed;

    private PayloadTypeRegistry(boolean serverbound) { this.serverbound = serverbound; }
    public static PayloadTypeRegistry playC2S() { return C2S; }
    public static PayloadTypeRegistry playS2C() { return S2C; }

    public <T extends CustomPayload> void register(CustomPayload.Id<T> id, PacketCodec<RegistryByteBuf, T> codec) {
        if (installed) throw new IllegalStateException("Registration after network setup: " + id);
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
                || NetworkRegistry.hasChannel(connection, NetworkPhase.PLAY, id.id()));
    }

    @SuppressWarnings("unchecked") // Registration pairs each typed ID with its codec above.
    public <T extends CustomPayload> void receive(CustomPayload.Id<T> id, BiConsumer<T, IPayloadContext> handler) {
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
        if (installed) throw new IllegalStateException("DRMD network already installed");
        C2S.verifyReceivers();
        installed = true;
    }

    /** Fired by the NeoForge mod bus once the shared registration pass has finished. */
    public static void bind(RegisterPayloadHandlersEvent event) {
        if (!installed) throw new IllegalStateException("DRMD network not initialized");
        var registrar = event.registrar(Integer.toString(FlightProtocol.VERSION)).executesOn(HandlerThread.MAIN);
        ROUTES.values().forEach(route -> route.bind(registrar));
    }

    private static final class Route<T extends CustomPayload> {
        final CustomPayload.Id<T> id;
        final PacketCodec<RegistryByteBuf, T> codec;
        boolean toServer, toClient;
        BiConsumer<T, IPayloadContext> server, client;

        Route(CustomPayload.Id<T> id, PacketCodec<RegistryByteBuf, T> codec) {
            this.id = id;
            this.codec = codec;
        }

        void bind(PayloadRegistrar registrar) {
            if (toServer && toClient) registrar.playBidirectional(id, codec, this::dispatch);
            else if (toServer) registrar.playToServer(id, codec, this::dispatch);
            else registrar.playToClient(id, codec, this::dispatch);
        }

        void dispatch(T message, IPayloadContext context) {
            if (!context.connection().isOpen()) return;
            var receiver = context.flow() == NetworkSide.SERVERBOUND ? server : client;
            if (receiver != null) receiver.accept(message, context);
        }
    }
}
