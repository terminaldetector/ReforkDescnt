package com.terminaldetector.drmd.cubic;

import dev.fallingcloud.bettercubicchunks.BetterCubicChunks;
import dev.fallingcloud.bettercubicchunks.client.ClientCubeHandler;
import dev.fallingcloud.bettercubicchunks.client.ClientCubicState;
import dev.fallingcloud.bettercubicchunks.client.VerticalDistanceOption;
import dev.fallingcloud.bettercubicchunks.net.CubeDataPayload;
import dev.fallingcloud.bettercubicchunks.net.CubeUnloadPayload;
import dev.fallingcloud.bettercubicchunks.net.CubicClientSettingsPayload;
import dev.fallingcloud.bettercubicchunks.net.CubicColumnPayload;
import dev.fallingcloud.bettercubicchunks.net.CubicHandshakePayload;
import dev.fallingcloud.bettercubicchunks.net.CubicNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.common.MinecraftForge;

/** Only resolved on the physical client. Forge queues packet handlers on the game thread. */
final class ForgeCubicClientNetwork {
    private static boolean sentSettings;

    private ForgeCubicClientNetwork() {}

    static void install() {
        MinecraftForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> {
            sentSettings = false;
            ClientCubicState.reset();
        });
    }

    static void receive(CustomPacketPayload packet, Connection connection) {
        var active = Minecraft.getInstance().getConnection();
        if (active == null || active.getConnection() != connection) return;
        switch (packet) {
            case CubicHandshakePayload handshake -> {
                sentSettings = false;
                ClientCubeHandler.handleHandshake(handshake);
                // The provider may send its settings through the SPI during the handshake.
                if (!sentSettings && connection.isConnected() && handshake.protocolVersion() == CubicNetworking.PROTOCOL_VERSION)
                    sendSettings(new CubicClientSettingsPayload(VerticalDistanceOption.get()));
                BetterCubicChunks.LOGGER.info("Forge cubic handshake: protocol={}, packing={}, vertical cap={}, settings sent={}",
                        handshake.protocolVersion(), handshake.positionPacking(), handshake.maxVerticalDistance(), sentSettings);
            }
            case CubicColumnPayload column -> ClientCubeHandler.handleColumn(column);
            case CubeDataPayload cube -> ClientCubeHandler.handleCubeData(cube);
            case CubeUnloadPayload unload -> ClientCubeHandler.handleCubeUnload(unload);
            default -> throw new IllegalArgumentException("Unexpected cubic payload " + packet.type().id());
        }
    }

    static boolean serverAcceptsSettings() {
        var handler = Minecraft.getInstance().getConnection();
        return handler != null && ForgeCubicNetwork.supports(handler.getConnection(), CubicNetworking.CLIENT_SETTINGS);
    }

    static void sendSettings(CustomPacketPayload settings) {
        if (!serverAcceptsSettings()) return;
        ForgeCubicNetwork.send(settings, Minecraft.getInstance().getConnection().getConnection());
        sentSettings = true;
    }
}
