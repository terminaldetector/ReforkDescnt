package com.terminaldetector.drmd.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.terminaldetector.drmd.client.planet.CubicDhCoverage;
import com.terminaldetector.drmd.forge.loader.PlatformLoader;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.lang.invoke.MethodHandles;

@Pseudo
@Mixin(targets = "com.seibel.distanthorizons.core.render.QuadTree.LodQuadTree", remap = false)
public abstract class CubicDhCoverageMixin {
    @Unique private volatile CubicDhCoverage drmd$coverage;
    @Unique private boolean drmd$checkedCoverage;

    @Inject(method = "updateAllRenderSections", at = @At("HEAD"), require = 0, remap = false)
    private void drmd$beginCoverage(@Coerce Object center, CallbackInfo ci) {
        if (!drmd$checkedCoverage) {
            drmd$checkedCoverage = true;
            var dh = PlatformLoader.getInstance().getModContainer("distanthorizons").orElse(null);
            if (dh != null && "3.3.4+cubic.1".equals(dh.version()) && !Boolean.getBoolean("drmd.disableDhCoverage"))
                drmd$coverage = CubicDhCoverage.bind(MethodHandles.lookup(), this, center);
        }
        if (drmd$coverage != null) drmd$coverage.begin(center);
    }

    @ModifyExpressionValue(method = "recursivelyUpdateRenderSectionNode",
            at = @At(value = "INVOKE", target = "Ljava/lang/Math;min(II)I"), require = 0, remap = false)
    private int drmd$refineMissingParent(int expected, @Local(argsOnly = true) long pos) {
        var coverage = drmd$coverage;
        return coverage == null ? expected : coverage.detail(pos, expected);
    }

    @Inject(method = "queuePosToReload(J)V", at = @At("HEAD"), require = 0, remap = false)
    private void drmd$updateCoverage(CallbackInfo ci) {
        if (drmd$coverage != null) drmd$coverage.changed();
    }

    @Inject(method = "close()V", at = @At("HEAD"), require = 0, remap = false)
    private void drmd$closeCoverage(CallbackInfo ci) {
        if (drmd$coverage != null) drmd$coverage.close();
    }
}
