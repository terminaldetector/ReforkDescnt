package com.terminaldetector.drmd.boardingcheck;

import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.fml.loading.FMLEnvironment;

/** Test-only entrypoint. Load in a disposable profile alongside the packaged production mod. */
@Mod("drmd_boardingcheck")
public final class BoardingcheckForge {
    public BoardingcheckForge(FMLJavaModLoadingContext context) {
        context.getModEventBus().addListener((FMLCommonSetupEvent event) -> event.enqueueWork(() -> {
            if (FMLEnvironment.dist == Dist.CLIENT) Client.start();
        }));
    }

    private static final class Client {
        static void start() {
            new BoardingCheck().onInitializeClient();
        }
    }
}
