package com.terminaldetector.drmd.mixin.forge;

import com.terminaldetector.drmd.forge.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.minecraft.client.MinecraftClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Run GL cleanup on the render thread while the window is still alive. */
@Mixin(MinecraftClient.class)
abstract class ForgeCloseMixin {
    @Inject(method = "close", at = @At("HEAD"))
    private void drmd$releaseClientResources(CallbackInfo ci) {
        ClientLifecycleEvents.CLIENT_STOPPING.fire((MinecraftClient) (Object) this);
    }
}
