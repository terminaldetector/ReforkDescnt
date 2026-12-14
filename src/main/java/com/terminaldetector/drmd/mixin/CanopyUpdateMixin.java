package com.terminaldetector.drmd.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.terminaldetector.drmd.world.geometry.HybridTerrain;
import net.minecraft.block.BlockState;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.BlockView;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ServerWorld.class)
abstract class CanopyUpdateMixin {
    // 1.21.1 uses these two reads exclusively for the NOT_SAME comparison after
    // marking the chunk for transmission and invalidating its path node cache.
    // Supply identical sentinels only to that comparison. Keep every notification,
    // and leave the real terrain collider intact for movement and ray queries.
    @WrapOperation(method = "updateListeners", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/block/BlockState;getCollisionShape(Lnet/minecraft/world/BlockView;Lnet/minecraft/util/math/BlockPos;)Lnet/minecraft/util/shape/VoxelShape;"),
            require = 2, allow = 2)
    private VoxelShape drmd$compareCanopy(BlockState state, BlockView view, BlockPos pos, Operation<VoxelShape> original,
                                          @Local(argsOnly = true, ordinal = 0) BlockState oldState,
                                          @Local(argsOnly = true, ordinal = 1) BlockState newState) {
        if (HybridTerrain.unchangedCanopy(view, oldState, newState)) return VoxelShapes.empty();
        return original.call(state, view, pos);
    }
}
