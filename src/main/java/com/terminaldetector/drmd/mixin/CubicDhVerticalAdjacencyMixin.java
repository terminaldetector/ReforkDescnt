package com.terminaldetector.drmd.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** Cubic DH inspects both faces of 4096 columns per DTO; most boundary lists stay empty. */
@Pseudo
@Mixin(targets = "com.seibel.distanthorizons.core.sql.dto.FullDataSourceV2DTO", remap = false)
public abstract class CubicDhVerticalAdjacencyMixin {
    @ModifyArg(method = "writeVerticalAdjacentDataToBlob",
            at = @At(value = "INVOKE", target = "Lit/unimi/dsi/fastutil/longs/LongArrayList;<init>(I)V"),
            index = 0, require = 0, remap = false)
    private static int drmd$deferBoundaryArray(int capacity) {
        return capacity == 1 ? 0 : capacity;
    }
}
