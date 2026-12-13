package com.terminaldetector.drmd.gate.mixin;

import com.terminaldetector.drmd.client.render.terrain.HybridTerrainModel;
import com.terminaldetector.drmd.gate.CubicTerrainCheck;
import com.terminaldetector.drmd.gate.NativeHybridCavityCheck;
import com.terminaldetector.drmd.world.geometry.HybridMesh;
import net.minecraft.block.BlockState;
import net.minecraft.client.render.model.BakedModel;
import net.minecraft.client.render.model.BakedQuad;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.BlockRenderView;
import net.minecraftforge.client.model.data.ModelData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

@Mixin(value = HybridTerrainModel.class, remap = false)
public abstract class CubicTerrainProbe {
    @Inject(method = "getModelData", at = @At("HEAD"), remap = false)
    private void begin(BlockRenderView world, BlockPos pos, BlockState state, ModelData data,
                       CallbackInfoReturnable<ModelData> ci) {
        CubicTerrainCheck.begin(state, pos);
        NativeHybridCavityCheck.begin(world, state, pos);
    }

    @Inject(method = "getModelData", at = @At("RETURN"), remap = false)
    private void end(CallbackInfoReturnable<ModelData> ci) {
        CubicTerrainCheck.end();
        NativeHybridCavityCheck.end();
    }

    @Inject(method = "emit", at = @At("TAIL"), remap = false)
    private static void emitted(List<BakedQuad> out, HybridMesh.Face face, int[] order, BakedQuad template,
                                int colour, BakedModel source, boolean emissive, CallbackInfo ci) {
        CubicTerrainCheck.face(face);
        NativeHybridCavityCheck.emitted(face, order);
    }
}
