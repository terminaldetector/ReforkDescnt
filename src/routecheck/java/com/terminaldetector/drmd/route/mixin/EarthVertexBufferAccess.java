package com.terminaldetector.drmd.route.mixin;
import net.minecraft.client.gl.VertexBuffer;


import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = VertexBuffer.class, remap = false)
public interface EarthVertexBufferAccess {
    @Accessor(value = "indexCount", remap = false)
    int getEarthProofIndexCount();
}
