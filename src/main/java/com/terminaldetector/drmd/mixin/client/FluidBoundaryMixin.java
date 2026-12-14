package com.terminaldetector.drmd.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.terminaldetector.drmd.world.geometry.NaturalGeometry;
import net.minecraft.block.BlockState;
import net.minecraft.client.render.block.FluidRenderer;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.BlockView;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(FluidRenderer.class)
abstract class FluidBoundaryMixin {
    // Alternate fluid renderers may replace this call entirely.
    @WrapOperation(method="isSideCovered(Lnet/minecraft/world/BlockView;Lnet/minecraft/util/math/Direction;FLnet/minecraft/util/math/BlockPos;Lnet/minecraft/block/BlockState;)Z",
            at=@At(value="INVOKE", target="Lnet/minecraft/block/BlockState;getCullingShape(Lnet/minecraft/world/BlockView;Lnet/minecraft/util/math/BlockPos;)Lnet/minecraft/util/shape/VoxelShape;"),
            require=0)
    private static VoxelShape drmd$fluidBoundary(BlockState state, BlockView world, BlockPos pos, Operation<VoxelShape> original) {
        var boundary=NaturalGeometry.fluidBoundary(state,world,pos);
        return boundary!=null ? boundary : original.call(state,world,pos);
    }
}
