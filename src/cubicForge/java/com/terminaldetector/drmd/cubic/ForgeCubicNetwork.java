package com.terminaldetector.drmd.cubic;

import dev.fallingcloud.bettercubicchunks.net.CubicNetworking;
import dev.fallingcloud.bettercubicchunks.platform.IPlatformNetworking;
import dev.fallingcloud.bettercubicchunks.server.net.ServerNetHandlers;
import net.minecraft.network.Connection;
import net.minecraft.network.ConnectionProtocol;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.network.CustomPayloadEvent;
import net.minecraftforge.fml.loading.FMLEnvironment;
import net.minecraftforge.network.Channel;
import net.minecraftforge.network.ChannelBuilder;
import net.minecraftforge.network.NetworkContext;
import dev.fallingcloud.bettercubicchunks.BetterCubicChunks;
import dev.fallingcloud.bettercubicchunks.net.CubicHandshakePayload;

/** Forge transport for the external cubic provider's public wire protocol. */
public final class ForgeCubicNetwork implements IPlatformNetworking {
    private static Channel<CustomPacketPayload> channel;

    // ServiceLoader may construct this before FML starts building mods.
    public ForgeCubicNetwork() {}

    public static void install() {
        channel = ChannelBuilder.named("drmd:cubic")
                .networkProtocolVersion(CubicNetworking.PROTOCOL_VERSION)
                .payloadChannel().play()
                .clientbound()
                .addMain(CubicNetworking.HANDSHAKE, CubicNetworking.HANDSHAKE_CODEC, ForgeCubicNetwork::receiveClient)
                .addMain(CubicNetworking.COLUMN, CubicNetworking.COLUMN_CODEC, ForgeCubicNetwork::receiveClient)
                .addMain(CubicNetworking.CUBE_DATA, CubicNetworking.CUBE_DATA_CODEC, ForgeCubicNetwork::receiveClient)
                .addMain(CubicNetworking.CUBE_UNLOAD, CubicNetworking.CUBE_UNLOAD_CODEC, ForgeCubicNetwork::receiveClient)
                .serverbound()
                .addMain(MissingPlayerCube.ID, MissingPlayerCube.CODEC, (packet, context) -> {
                    var sender = context.getSender();
                    if (sender != null && context.getConnection().isConnected()
                            && sender.connection == context.getConnection().getPacketListener())
                        packet.handle(sender);
                })
                .addMain(CubicNetworking.CLIENT_SETTINGS, CubicNetworking.CLIENT_SETTINGS_CODEC, (settings, context) -> {
                    var sender = context.getSender();
                    if (sender != null && context.getConnection().isConnected()
                            && sender.connection == context.getConnection().getPacketListener())
                        ServerNetHandlers.handleClientSettings(sender, settings);
                }).build();
        MinecraftForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedInEvent event) -> {
            if (event.getEntity() instanceof ServerPlayer player && player.connection != null)
                ServerNetHandlers.onPlayerJoin(player);
        });
        if (FMLEnvironment.dist == Dist.CLIENT) ForgeCubicClientNetwork.install();
    }

    private static void receiveClient(CustomPacketPayload packet, CustomPayloadEvent.Context context) {
        if (context.isClientSide() && context.getConnection().isConnected())
            ForgeCubicClientNetwork.receive(packet, context.getConnection());
    }

    @Override
    public void sendToPlayer(ServerPlayer player, CustomPacketPayload packet) {
        if (player.connection == null) return;
        var connection = player.connection.getConnection();
        if (packet instanceof CubicHandshakePayload)
            BetterCubicChunks.LOGGER.info("Forge cubic join: type={}, protocol={}, handshake advertised={}",
                    NetworkContext.get(connection).getType(), connection.getProtocol(),
                    NetworkContext.get(connection).getRemoteChannels().contains(packet.type().id()));
        if (connection.getPacketListener() == player.connection && supports(connection, packet.type()))
            channel.send(packet, connection);
    }

    @Override
    public void sendToServer(CustomPacketPayload packet) {
        if (FMLEnvironment.dist == Dist.CLIENT && CubicNetworking.CLIENT_SETTINGS.equals(packet.type()))
            ForgeCubicClientNetwork.sendSettings(packet);
    }

    @Override
    public boolean canServerReceive(CustomPacketPayload.Type<?> type) {
        return FMLEnvironment.dist == Dist.CLIENT && CubicNetworking.CLIENT_SETTINGS.equals(type)
                && ForgeCubicClientNetwork.serverAcceptsSettings();
    }

    static boolean supports(Connection connection, CustomPacketPayload.Type<?> type) {
        return channel != null && connection.isConnected() && connection.getProtocol() == ConnectionProtocol.PLAY
                && (connection.isMemoryConnection() || NetworkContext.get(connection).getRemoteChannels().contains(type.id()));
    }

    static void send(CustomPacketPayload packet, Connection connection) {
        channel.send(packet, connection);
    }
}
