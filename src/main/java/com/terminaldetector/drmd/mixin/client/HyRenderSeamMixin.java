package com.terminaldetector.drmd.mixin.client;

import com.terminaldetector.drmd.client.render.terrain.SeamUpdates;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.client.render.Camera;
import net.minecraft.client.render.WorldRenderer;
import net.minecraft.client.render.chunk.ChunkBuilder;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(WorldRenderer.class)
abstract class HyRenderSeamMixin {
    @Shadow @Final private ObjectArrayList<ChunkBuilder.BuiltChunk> builtChunks;

    // Alternate terrain renderers can replace the entire vanilla compile pass.
    @Inject(method="updateChunks",at=@At("HEAD"),require=0)
    private void drmd$compileSeam(Camera camera, CallbackInfo ci) {
        SeamUpdates.flush(builtChunks, ((WorldRenderer)(Object)this).getChunkBuilder());
    }
}
