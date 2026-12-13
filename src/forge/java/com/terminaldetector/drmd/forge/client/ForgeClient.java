package com.terminaldetector.drmd.forge.client;

import com.terminaldetector.drmd.forge.client.event.lifecycle.v1.ClientEntityEvents;
import com.terminaldetector.drmd.forge.client.event.lifecycle.v1.ClientTickEvents;
import com.terminaldetector.drmd.forge.client.event.lifecycle.v1.ClientLifecycleEvents;
import com.terminaldetector.drmd.forge.client.rendering.v1.HudRenderCallback;
import com.terminaldetector.drmd.forge.client.rendering.v1.WorldRenderEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.world.ClientWorld;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;

import java.util.function.Consumer;

/** Installs only on the physical client, before shared client initialization. */
public final class ForgeClient {
    private static IEventBus modBus;

    private ForgeClient() {}

    public static void install(IEventBus bus) {
        modBus = bus;
        modBus.addListener(HudRenderCallback::addLayer);
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> WorldRenderEvents.close());

        var game = MinecraftForge.EVENT_BUS;
        game.addListener(WorldRenderEvents::stage);
        game.addListener((TickEvent.ClientTickEvent.Pre event) ->
                ClientTickEvents.START_CLIENT_TICK.fire(MinecraftClient.getInstance()));
        game.addListener((TickEvent.ClientTickEvent.Post event) ->
                ClientTickEvents.END_CLIENT_TICK.fire(MinecraftClient.getInstance()));
        // Join can be cancelled. Observe the final decision and never index server entities
        // in the integrated client's spatial cache.
        game.addListener(EventPriority.LOWEST, false, EntityJoinLevelEvent.class, event -> {
            if (event.getLevel() instanceof ClientWorld world) {
                ClientEntityEvents.ENTITY_LOAD.fire(event.getEntity(), world);
            }
        });
        game.addListener((EntityLeaveLevelEvent event) -> {
            if (event.getLevel() instanceof ClientWorld world) {
                ClientEntityEvents.ENTITY_UNLOAD.fire(event.getEntity(), world);
            }
        });
    }

    public static <E extends Event> void onModEvent(Class<E> type, Consumer<E> listener) {
        modBus.addListener(EventPriority.NORMAL, false, type, listener);
    }

    public static void enqueueSetup(Runnable work) {
        onModEvent(FMLClientSetupEvent.class, event -> event.enqueueWork(work));
    }

    public static void registerScreens(Runnable registration) {
        enqueueSetup(registration);
    }
}
