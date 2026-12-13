package com.terminaldetector.drmd.forge.event.lifecycle.v1;

import com.terminaldetector.drmd.forge.event.Hook;
import java.util.function.BiConsumer;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.world.ServerWorld;

public final class ServerWorldEvents {
    private ServerWorldEvents() {}
    public static final Hook<BiConsumer<MinecraftServer, ServerWorld>> UNLOAD = new Hook<>();
}
