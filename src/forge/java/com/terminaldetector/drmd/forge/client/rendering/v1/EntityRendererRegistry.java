package com.terminaldetector.drmd.forge.client.rendering.v1;

import com.terminaldetector.drmd.forge.client.ForgeClient;
import net.minecraft.client.render.entity.EntityRendererFactory;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraftforge.client.event.EntityRenderersEvent;

public final class EntityRendererRegistry {
    private EntityRendererRegistry() {}

    public static <T extends Entity> void register(EntityType<? extends T> type, EntityRendererFactory<T> factory) {
        ForgeClient.onModEvent(EntityRenderersEvent.RegisterRenderers.class,
                event -> event.registerEntityRenderer(type, factory));
    }
}
