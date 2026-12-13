package com.terminaldetector.drmd.forge.entity.event.v1;

import com.terminaldetector.drmd.forge.event.Hook;
import net.minecraft.server.network.ServerPlayerEntity;

public final class ServerPlayerEvents {
    private ServerPlayerEvents() {}
    public static final Hook<Respawn> AFTER_RESPAWN = new Hook<>();

    @FunctionalInterface
    public interface Respawn {
        void respawn(ServerPlayerEntity original, ServerPlayerEntity current, boolean alive);
    }
}
