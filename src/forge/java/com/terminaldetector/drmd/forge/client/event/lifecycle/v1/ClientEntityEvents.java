package com.terminaldetector.drmd.forge.client.event.lifecycle.v1;

import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;

public final class ClientEntityEvents {
    public static final ClientEntityEvents ENTITY_LOAD = new ClientEntityEvents();
    public static final ClientEntityEvents ENTITY_UNLOAD = new ClientEntityEvents();

    private final List<BiConsumer<Entity, ClientWorld>> listeners = new ArrayList<>();

    private ClientEntityEvents() {}

    public void register(BiConsumer<Entity, ClientWorld> listener) {
        listeners.add(listener);
    }

    public void fire(Entity entity, ClientWorld world) {
        for (var listener : listeners) listener.accept(entity, world);
    }
}
