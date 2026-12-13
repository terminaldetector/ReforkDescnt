package com.terminaldetector.drmd.route;

import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.fml.loading.FMLEnvironment;

/** Disposable, local single-player fixture. Never package in the production mod. */
@Mod("drmd_routecheck")
public final class RouteCheckForge {
    public RouteCheckForge(FMLJavaModLoadingContext context) {
        if (FMLEnvironment.dist == Dist.CLIENT && Boolean.getBoolean("drmd.test.orbitRoute")) {
            context.getModEventBus().addListener((FMLCommonSetupEvent event) ->
                    event.enqueueWork(() -> new AltitudeSkyRoute().onInitializeClient()));
        }
    }
}
