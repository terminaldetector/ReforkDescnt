package com.terminaldetector.drmd.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.terminaldetector.drmd.world.compat.DeferredPostProcessing;
import it.unimi.dsi.fastutil.shorts.ShortList;
import net.minecraft.world.ChunkSerializer;
import net.minecraft.world.chunk.Chunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/** BCC omits column post-processing in toNbt, after Java has already evaluated its
 * argument. Do not materialize up to 64K empty references just to discard them.
 * Only intercept this read-only serializer call. Keep every populated index intact. */
@Mixin(ChunkSerializer.class)
public abstract class CubicPostSaveMixin {
    @Unique private static final ShortList[] DRMD_EMPTY_POST = new ShortList[0];

    @WrapOperation(method = "serialize", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/chunk/Chunk;getPostProcessingLists()[Lit/unimi/dsi/fastutil/shorts/ShortList;"),
            require = 1, allow = 1)
    private static ShortList[] drmd$savePost(Chunk column, Operation<ShortList[]> original) {
        if (column instanceof DeferredPostProcessing lazy && lazy.drmd$unallocatedPostSlots())
            return DRMD_EMPTY_POST;
        return original.call(column);
    }
}
