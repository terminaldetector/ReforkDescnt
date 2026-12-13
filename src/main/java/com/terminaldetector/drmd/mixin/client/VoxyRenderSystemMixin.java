package com.terminaldetector.drmd.mixin.client;

import com.terminaldetector.drmd.client.planet.VoxyCoverage;
import com.terminaldetector.drmd.client.portal.OffscreenWorldView;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Optional 1.21.1 Voxy backports. Use exact signatures so unknown renderer variants stay untouched. */
@Pseudo
@Mixin(targets = "me.cortex.voxy.client.core.VoxyRenderSystem", remap = false)
public abstract class VoxyRenderSystemMixin {
    // Voxy reuses the primary viewport and temporal history. Leave the original camera intact
    // for portals and mirrors. A null viewport is also Voxy's own shadow-pass convention.
    @Inject(method = "setupViewport(Lnet/caffeinemc/mods/sodium/client/render/chunk/ChunkRenderMatrices;DDD)Lme/cortex/voxy/client/core/rendering/Viewport;",
            at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private void drmd$keepPrimaryViewport(CallbackInfoReturnable<Object> ci) {
        if (OffscreenWorldView.busy()) ci.setReturnValue(null);
    }

    @Inject(method = "renderOpaque(Lme/cortex/voxy/client/core/rendering/Viewport;)V",
            at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private void drmd$skipSecondaryTerrain(CallbackInfo ci) {
        if (OffscreenWorldView.busy()) ci.cancel();
    }

    // Null, empty and shadow viewports can all return early. Only a completed pipeline replaces
    // the fallback. This works even when rendering is disabled without unloading the mod.
    @Inject(method = "renderOpaque(Lme/cortex/voxy/client/core/rendering/Viewport;)V",
            at = @At(value = "INVOKE", shift = At.Shift.AFTER, remap = false,
                    target = "Lme/cortex/voxy/client/core/AbstractRenderPipeline;runPipeline(Lme/cortex/voxy/client/core/rendering/Viewport;III)V"),
            require = 0, remap = false)
    private void drmd$observeTerrain(CallbackInfo ci) {
        VoxyCoverage.terrainRendered();
    }
}
