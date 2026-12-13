package com.terminaldetector.drmd.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import com.terminaldetector.drmd.world.compat.CubicDhProjection;
import net.minecraft.block.BlockState;
import net.minecraft.world.World;
import net.minecraft.world.chunk.PalettedContainer;
import net.minecraft.world.chunk.WorldChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** BCC cubic API v1 copies four resident palettes on the owner thread. Its encoder
 * later runs without block entities, so the material must be resolved before handoff. */
@Pseudo
@Mixin(targets = "dev.fallingcloud.bettercubicchunks.compat.dh.cubic.DhCubicHandOff", remap = false)
public abstract class CubicDhCarvedSnapshotMixin {
    // Only the final return has a complete copy. Earlier returns reject unavailable cubes.
    @Inject(method = "copy", at = @At("TAIL"), remap = false, require = 0)
    private static void drmd$projectCuts(World level, long key, CallbackInfoReturnable<?> result,
                                        @Local WorldChunk chunk, @Local(index = 8) int firstCubeY,
                                        @Local PalettedContainer<BlockState>[] states) {
        if (result.getReturnValue() != null && chunk.getWorld() == level)
            CubicDhProjection.apply(chunk, firstCubeY, states);
    }
}
