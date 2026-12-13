package com.terminaldetector.drmd.cubic.mixin;

import dev.fallingcloud.bettercubicchunks.chunk.ICubicColumn;
import dev.fallingcloud.bettercubicchunks.server.gen.CubeScratchChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * BCC's scratch override bypasses the sparse search in ChunkAccess. During generation
 * its backing array still spans the entire HUGE column, even for a single cube.
 * Use absolute indices and the overlay only. getSections() can expose a subarray,
 * getSection() can materialize air and getBlockState() can read the live column.
 */
@Mixin(value = CubeScratchChunk.class, remap = false)
public abstract class ScratchHeightMixin {
    @Shadow public abstract LevelChunkSection overlaySection(int index);

    @Inject(method = "getHighestFilledSectionIndex()I", at = @At("HEAD"), cancellable = true, require = 1)
    private void drmd$highestScratchSection(CallbackInfoReturnable<Integer> ci) {
        var state = ((ICubicColumn) this).bcc$state();
        if (state == null || state.sectionCount() <= 4096) return;
        var indices = state.materializedSections();
        for (int i = state.highestMaterialized(); i >= 0; i = indices.previousSetBit(i - 1)) {
            var section = overlaySection(i);
            if (section != null && !section.hasOnlyAir()) {
                ci.setReturnValue(i);
                return;
            }
        }
        ci.setReturnValue(-1);
    }
}
