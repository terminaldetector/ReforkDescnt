package com.terminaldetector.drmd.gate.mixin;

import com.terminaldetector.drmd.client.render.terrain.CarvedWaterRendering;
import com.terminaldetector.drmd.gate.NativeHybridCavityCheck;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.fluid.FluidState;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.BlockRenderView;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Observe only the Forge carved-water path that submits vertices to the real fluid buffer. */
@Mixin(value = CarvedWaterRendering.class, remap = false)
public class HybridFluidHandlerProbe {
    @Inject(method = "render", at = @At("HEAD"), remap = false)
    private static void begin(BlockRenderView world, BlockPos pos, VertexConsumer vertices, FluidState fluid,
                              CallbackInfoReturnable<Boolean> ci) {
        NativeHybridCavityCheck.waterBegin(pos, world.getBlockState(pos), fluid);
    }

    @Inject(method = "render", at = @At("RETURN"), remap = false)
    private static void complete(CallbackInfoReturnable<Boolean> ci) {
        NativeHybridCavityCheck.waterEnd();
    }
}
