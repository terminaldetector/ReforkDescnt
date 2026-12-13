package com.terminaldetector.drmd.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import it.unimi.dsi.fastutil.shorts.ShortList;
import net.minecraft.world.chunk.ProtoChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Both ProtoChunk writers bypass Chunk's public getter in 1.21.1. */
@Mixin(ProtoChunk.class)
public abstract class ProtoPostProcessingMixin {
    @ModifyExpressionValue(method = {"markBlockForPostProcessing(Lnet/minecraft/util/math/BlockPos;)V",
            "markBlockForPostProcessing(SI)V"}, at = @At(value = "FIELD",
            target = "Lnet/minecraft/world/chunk/ProtoChunk;postProcessingLists:[Lit/unimi/dsi/fastutil/shorts/ShortList;"),
            require = 2, allow = 2)
    private ShortList[] drmd$writablePostSlots(ShortList[] original) {
        return original.length != 0 ? original : ((ProtoChunk) (Object) this).getPostProcessingLists();
    }
}
