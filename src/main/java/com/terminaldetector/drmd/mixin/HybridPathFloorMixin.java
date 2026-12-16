package com.terminaldetector.drmd.mixin;

import com.terminaldetector.drmd.world.geometry.NaturalGeometry;
import net.minecraft.entity.ai.pathing.LandPathNodeMaker;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.BlockView;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Pathfinding only asks for the highest occupied row under the target.
 * Do not replace the actual collider used to walk, pick or collide with the block. */
@Mixin(LandPathNodeMaker.class)
public abstract class HybridPathFloorMixin {
    @Inject(method = "getFeetY(Lnet/minecraft/world/BlockView;Lnet/minecraft/util/math/BlockPos;)D",
            at = @At("HEAD"), cancellable = true, require = 1)
    private static void drmd$pathFloor(BlockView world, BlockPos target, CallbackInfoReturnable<Double> result) {
        BlockPos below = target.down();
        var state = world.getBlockState(below);
        if (NaturalGeometry.usesLiveShape(state,world))
            result.setReturnValue(below.getY() + NaturalGeometry.pathHeight(state,world,below));
    }
}
