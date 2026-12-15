package com.terminaldetector.drmd.mixin.client;

import com.terminaldetector.drmd.forge.loader.PlatformLoader;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * In DH 3.3.4+cubic.1 both providers publish their level to FullDataUpdatePropagatorV2
 * before the level assigns its final clientside module. Its 250 ms regeneration poll
 * can consequently call isRendering() on a partially constructed level. Publish the
 * completed constructor to that worker. Reporting "not rendering yet" leaves the
 * parent/child updates and the next regular regeneration poll intact.
 */
@Pseudo
@Mixin(targets = {
        "com.seibel.distanthorizons.core.level.DhClientServerLevel",
        "com.seibel.distanthorizons.core.level.DhClientLevel"
}, remap = false)
public abstract class CubicDhLevelStartupMixin {
    @Unique private volatile boolean drmd$dhLevelReady;

    @Inject(method = "<init>", at = @At("RETURN"), require = 0, remap = false)
    private void drmd$publishLevel(CallbackInfo ci) {
        drmd$dhLevelReady = true;
    }

    @Inject(method = "isRendering()Z", at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private void drmd$checkLevelReady(CallbackInfoReturnable<Boolean> cir) {
        if (drmd$dhLevelReady) return;
        // Check the loader only on a raced read. Other DH versions keep their own startup semantics.
        var dh = PlatformLoader.getInstance().getModContainer("distanthorizons").orElse(null);
        if (dh != null && "3.3.4+cubic.1".equals(dh.version())) cir.setReturnValue(false);
    }
}
