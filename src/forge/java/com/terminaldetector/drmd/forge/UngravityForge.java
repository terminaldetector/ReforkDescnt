package com.terminaldetector.drmd.forge;

import com.terminaldetector.drmd.DescentMod;
import com.terminaldetector.drmd.client.DescentClient;
import com.terminaldetector.drmd.forge.client.ForgeClient;
import com.terminaldetector.drmd.forge.client.model.ForgeModels;
import com.terminaldetector.drmd.forge.event.ServerEvents;
import com.terminaldetector.drmd.forge.networking.ForgeNetwork;
import com.terminaldetector.drmd.forge.registry.ForgeRegistries;
import com.terminaldetector.drmd.forge.resource.ForgeResources;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.fml.loading.FMLEnvironment;

@Mod(DescentMod.MOD_ID)
public final class UngravityForge {
    public UngravityForge(FMLJavaModLoadingContext context) {
        var bus = context.getModEventBus();
        ServerEvents.install();
        ForgeResources.install(bus);
        if (FMLEnvironment.dist == Dist.CLIENT) Client.install(bus);
        ForgeRegistries.install(bus, () -> {
            new DescentMod().onInitialize();
            ForgeNetwork.install();
        });
        if (FMLEnvironment.dist == Dist.CLIENT) {
            bus.addListener(net.minecraftforge.eventbus.api.EventPriority.LOW, false,
                    net.minecraftforge.event.entity.EntityAttributeCreationEvent.class, event -> Client.initialize());
        }
    }

    private static final class Client {
        static void install(IEventBus bus) {
            ForgeClient.install(bus);
            ForgeResources.installClient(bus);
            ForgeModels.install(bus);
        }

        static void initialize() {
            new DescentClient().onInitializeClient();
            ForgeNetwork.installClient();
        }
    }
}
