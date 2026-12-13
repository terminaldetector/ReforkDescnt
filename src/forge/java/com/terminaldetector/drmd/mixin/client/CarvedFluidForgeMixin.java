package com.terminaldetector.drmd.mixin.client;

import com.terminaldetector.drmd.client.render.terrain.CarvedWaterRendering;
import com.terminaldetector.drmd.world.micro.CarvedBlock;
import net.minecraft.block.BlockState;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.block.BlockRenderManager;
import net.minecraft.fluid.FluidState;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.BlockRenderView;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(BlockRenderManager.class)
abstract class CarvedFluidForgeMixin {
    @Inject(method = "renderFluid", at = @At("HEAD"), cancellable = true)
    private void drmd$carvedFluid(BlockPos pos, BlockRenderView view, VertexConsumer vertices,
                                 BlockState state, FluidState fluid, CallbackInfo ci) {
        if (state.getBlock() instanceof CarvedBlock && state.get(Properties.WATERLOGGED)
                && fluid.isIn(FluidTags.WATER) && CarvedWaterRendering.render(view, pos, vertices, fluid)) {
            ci.cancel();
        }
    }
}
