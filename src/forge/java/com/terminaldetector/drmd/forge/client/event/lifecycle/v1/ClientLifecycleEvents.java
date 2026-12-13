package com.terminaldetector.drmd.forge.client.event.lifecycle.v1;

import com.terminaldetector.drmd.forge.client.ClientCallbacks;
import net.minecraft.client.MinecraftClient;

public final class ClientLifecycleEvents {
    public static final ClientCallbacks<MinecraftClient> CLIENT_STOPPING = new ClientCallbacks<>();

    private ClientLifecycleEvents() {}
}
