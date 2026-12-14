package com.terminaldetector.drmd.mixin.client;

import com.terminaldetector.drmd.client.planet.DhTerrainCoverage;
import com.terminaldetector.drmd.client.portal.OffscreenWorldView;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** DH keeps its temporal history and render targets for the primary camera. */
@Pseudo
@Mixin(targets = "com.seibel.distanthorizons.core.api.internal.ClientApi", remap = false)
public class CubicDhSecondaryViewMixin {
    @Inject(method = {"renderLods", "renderDeferredLodsForShaders", "renderFadeOpaque", "renderFadeTransparent"},
            at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private void drmd$skipSharedLodTargets(CallbackInfo ci) {
        if (OffscreenWorldView.busy()) ci.cancel();
    }

    @Inject(method = "renderLods()V", at = @At("RETURN"), require = 0, remap = false)
    private void drmd$finishedPrimaryLods(CallbackInfo ci) {
        DhTerrainCoverage.finishedLods();
    }
}
