package com.terminaldetector.drmd.forge.client.event.lifecycle.v1;

import com.terminaldetector.drmd.forge.client.ClientCallbacks;
import net.minecraft.client.MinecraftClient;

public final class ClientTickEvents {
    public static final ClientCallbacks<MinecraftClient> START_CLIENT_TICK = new ClientCallbacks<>();
    public static final ClientCallbacks<MinecraftClient> END_CLIENT_TICK = new ClientCallbacks<>();

    private ClientTickEvents() {}
}
