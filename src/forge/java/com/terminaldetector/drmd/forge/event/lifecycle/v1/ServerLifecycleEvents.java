package com.terminaldetector.drmd.forge.event.lifecycle.v1;

import com.terminaldetector.drmd.forge.event.Hook;
import java.util.function.Consumer;
import net.minecraft.server.MinecraftServer;

public final class ServerLifecycleEvents {
    private ServerLifecycleEvents() {}
    public static final Hook<Consumer<MinecraftServer>> SERVER_STARTED = new Hook<>();
    public static final Hook<Consumer<MinecraftServer>> SERVER_STOPPING = new Hook<>();
    public static final Hook<Consumer<MinecraftServer>> SERVER_STOPPED = new Hook<>();
}
