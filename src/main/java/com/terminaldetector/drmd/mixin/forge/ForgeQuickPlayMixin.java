package com.terminaldetector.drmd.mixin.forge;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.QuickPlay;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(QuickPlay.class)
abstract class ForgeQuickPlayMixin {
    // Forge 52.1.2 runs the initial screen action before completeModLoading starts its
    // event bus. Opening a save there loses RegisterCommandsEvent for every mod.
    // send always queues, even on the client thread, so bootstrap finishes first.
    @WrapMethod(method = "startSingleplayer")
    private static void drmd$queueLocalSave(MinecraftClient client, String folder, Operation<Void> original) {
        client.send(() -> original.call(client, folder));
    }
}
