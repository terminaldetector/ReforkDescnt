package com.terminaldetector.drmd.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.terminaldetector.drmd.client.cloud.AltitudeCloudRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/** In the bundled DH renderer, the first config read deactivates each cloud box before returning. */
@Pseudo
@Mixin(targets = "com.seibel.distanthorizons.core.render.renderer.CloudRenderHandler", remap = false)
public class CubicDhCloudMixin {
    @ModifyExpressionValue(method = "preRender", require = 0, remap = false,
            at = @At(value = "INVOKE", target = "Ljava/lang/Boolean;booleanValue()Z", ordinal = 0, remap = false))
    private boolean drmd$onlyOneCloudLayer(boolean enabled) {
        return enabled && !AltitudeCloudRenderer.suppressExternalClouds();
    }
}
