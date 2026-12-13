package com.terminaldetector.drmd.forge.resource;

import net.minecraft.resource.ResourceType;
import net.minecraftforge.client.event.RegisterClientReloadListenersEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.AddPackFindersEvent;
import net.minecraftforge.event.AddReloadListenerEvent;
import net.minecraftforge.eventbus.api.IEventBus;

public final class ForgeResources {
    private ForgeResources() {}

    public static void install(IEventBus modBus) {
        modBus.addListener((AddPackFindersEvent event) -> {
            if (event.getPackType() == ResourceType.SERVER_DATA) {
                event.addRepositorySource(ResourceManagerHelper::findDataPacks);
            }
        });
        // The server replaces its resource manager on every reload, including integrated server restarts.
        MinecraftForge.EVENT_BUS.addListener((AddReloadListenerEvent event) ->
                ResourceManagerHelper.get(ResourceType.SERVER_DATA).registerWith(event::addListener));
    }

    public static void installClient(IEventBus modBus) {
        modBus.addListener((RegisterClientReloadListenersEvent event) ->
                ResourceManagerHelper.get(ResourceType.CLIENT_RESOURCES).registerWith(event::registerReloadListener));
    }
}
