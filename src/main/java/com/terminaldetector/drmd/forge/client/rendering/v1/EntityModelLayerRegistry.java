package com.terminaldetector.drmd.forge.client.rendering.v1;

import com.terminaldetector.drmd.forge.client.ForgeClient;
import net.minecraft.client.model.TexturedModelData;
import net.minecraft.client.render.entity.model.EntityModelLayer;
import net.minecraftforge.client.event.EntityRenderersEvent;

import java.util.function.Supplier;

public final class EntityModelLayerRegistry {
    private EntityModelLayerRegistry() {}

    public static void registerModelLayer(EntityModelLayer layer, Supplier<TexturedModelData> factory) {
        ForgeClient.onModEvent(EntityRenderersEvent.RegisterLayerDefinitions.class,
                event -> event.registerLayerDefinition(layer, factory));
    }
}
