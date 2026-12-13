package com.terminaldetector.drmd.forge.entity.event.v1;

import com.terminaldetector.drmd.forge.event.Hook;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;

public final class ServerEntityWorldChangeEvents {
    private ServerEntityWorldChangeEvents() {}
    public static final Hook<Change> AFTER_PLAYER_CHANGE_WORLD = new Hook<>();

    @FunctionalInterface
    public interface Change {
        void change(ServerPlayerEntity player, ServerWorld previous, ServerWorld current);
    }
}
