package com.terminaldetector.drmd.forge.event.lifecycle.v1;

import com.terminaldetector.drmd.forge.event.Hook;
import java.util.function.BiConsumer;
import net.minecraft.entity.Entity;
import net.minecraft.server.world.ServerWorld;

public final class ServerEntityEvents {
    private ServerEntityEvents() {}
    public static final Hook<BiConsumer<Entity, ServerWorld>> ENTITY_LOAD = new Hook<>();
    public static final Hook<BiConsumer<Entity, ServerWorld>> ENTITY_UNLOAD = new Hook<>();
}
