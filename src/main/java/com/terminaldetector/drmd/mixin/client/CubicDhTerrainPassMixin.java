package com.terminaldetector.drmd.mixin.client;

import com.terminaldetector.drmd.client.planet.DhTerrainCoverage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** DH 3.3.4 cubic API 7.2. Either step can be cancelled by another renderer.
 * A stale texture name, or entry into ClientApi.renderLods, cannot certify a frame. */
@Pseudo
@Mixin(targets = "com.seibel.distanthorizons.core.render.renderer.LodRenderer", remap = false)
public abstract class CubicDhTerrainPassMixin {
    private static final String drmd$pass = "renderTerrain(Lcom/seibel/distanthorizons/core/render/RenderParams;"
            + "Lcom/seibel/distanthorizons/core/wrapperInterfaces/minecraft/IProfilerWrapper;Z)V";
    private static final String drmd$meta = "Lcom/seibel/distanthorizons/core/wrapperInterfaces/render/renderPass/IDhMetaRenderer;";
    private static final String drmd$arg = "(Lcom/seibel/distanthorizons/core/render/RenderParams;)V";

    @Inject(method = drmd$pass, at = @At("HEAD"), require = 0, remap = false)
    private void drmd$startingTerrain(CallbackInfo ci) {
        DhTerrainCoverage.enteredTerrain();
    }

    @Inject(method = drmd$pass, at = @At(value = "INVOKE", shift = At.Shift.AFTER,
            target = drmd$meta + "clearDhDepthAndColorTextures" + drmd$arg), require = 0, remap = false)
    private void drmd$clearedTerrain(CallbackInfo ci) {
        DhTerrainCoverage.cleared();
    }

    @Inject(method = drmd$pass, at = @At(value = "INVOKE", shift = At.Shift.AFTER,
            target = drmd$meta + "copyToMcTexture" + drmd$arg), require = 0, remap = false)
    private void drmd$appliedTerrain(@Coerce Object params, @Coerce Object profiler, boolean transparent, CallbackInfo ci) {
        DhTerrainCoverage.applied(params);
    }
}
