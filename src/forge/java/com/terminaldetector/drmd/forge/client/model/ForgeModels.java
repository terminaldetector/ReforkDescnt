package com.terminaldetector.drmd.forge.client.model;

import net.minecraftforge.client.event.ModelEvent;
import net.minecraftforge.eventbus.api.IEventBus;

import java.util.function.Consumer;

/** Shared client registration runs after block and item registries are populated. */
public final class ForgeModels {
    private static IEventBus bus;

    private ForgeModels() {}

    public static void install(IEventBus modBus) {
        bus = modBus;
    }

    public static void addModels(Consumer<ModelEvent.RegisterAdditional> registration) {
        bus.addListener(net.minecraftforge.eventbus.api.EventPriority.NORMAL, false, ModelEvent.RegisterAdditional.class, registration);
    }

    public static void onBake(Consumer<ModelEvent.ModifyBakingResult> modifier) {
        bus.addListener(net.minecraftforge.eventbus.api.EventPriority.NORMAL, false, ModelEvent.ModifyBakingResult.class, modifier);
    }
}
