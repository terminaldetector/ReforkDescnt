package com.terminaldetector.drmd.route.mixin;
import net.minecraft.client.gl.VertexBuffer;
import net.minecraft.client.gl.ShaderProgram;


import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import com.terminaldetector.drmd.route.EarthDrawWitness;

@Mixin(targets = "com.terminaldetector.drmd.client.sky.EarthSurfaceProxy", remap = false)
public class EarthDrawProbe {
    @Shadow private static VertexBuffer buffer;

    @Inject(method = "draw", at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/vertex/VertexBuffer;drawWithShader(Lorg/joml/Matrix4f;Lorg/joml/Matrix4f;Lnet/minecraft/client/renderer/ShaderInstance;)V",
            shift = At.Shift.AFTER, remap = false), require = 1)
    private static void captureNativeDraw(CallbackInfo ci) {
        EarthDrawWitness.rendered(((EarthVertexBufferAccess) buffer).getEarthProofIndexCount());
    }
}
