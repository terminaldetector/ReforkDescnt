package com.terminaldetector.drmd.forge.networking;

import com.terminaldetector.drmd.forge.networking.v1.PayloadTypeRegistry;
import com.terminaldetector.drmd.forge.networking.v1.PlayerLookup;

public final class ForgeNetwork {
    private ForgeNetwork() {}

    public static void install() {
        PayloadTypeRegistry.install();
        PlayerLookup.install();
    }

    public static void installClient() {
        PayloadTypeRegistry.playS2C().verifyReceivers();
    }
}
