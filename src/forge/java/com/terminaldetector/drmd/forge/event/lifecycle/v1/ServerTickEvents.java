package com.terminaldetector.drmd.forge.event.lifecycle.v1;

import com.terminaldetector.drmd.forge.event.Hook;
import java.util.function.Consumer;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.world.ServerWorld;

public final class ServerTickEvents {
    private ServerTickEvents() {}
    public static final Hook<Consumer<MinecraftServer>> START_SERVER_TICK = new Hook<>();
    public static final Hook<Consumer<MinecraftServer>> END_SERVER_TICK = new Hook<>();
    public static final Hook<Consumer<ServerWorld>> START_WORLD_TICK = new Hook<>();
    public static final Hook<Consumer<ServerWorld>> END_WORLD_TICK = new Hook<>();
}
