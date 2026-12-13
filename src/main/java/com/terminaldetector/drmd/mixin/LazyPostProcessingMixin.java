package com.terminaldetector.drmd.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import it.unimi.dsi.fastutil.shorts.ShortList;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.WrapperProtoChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/** Defer the second per-section array only on known proto implementations.
 * WorldChunk copies into its own field in the constructor. Unknown subclasses
 * may index that protected field directly, so both keep vanilla allocation. */
@Mixin(Chunk.class)
public abstract class LazyPostProcessingMixin implements com.terminaldetector.drmd.world.compat.DeferredPostProcessing {
    @Unique private int drmd$postSlots;
    @Unique private volatile ShortList[] drmd$expandedPost;

    @ModifyExpressionValue(method = "<init>", at = @At(value = "INVOKE", ordinal = 1,
            target = "Lnet/minecraft/world/HeightLimitView;countVerticalSections()I"), require = 1, allow = 1)
    private int drmd$initialPostSlots(int sections) {
        if (sections <= 16_384) return sections;
        Class<?> type = getClass();
        if (type != ProtoChunk.class && type != WrapperProtoChunk.class
                && !type.getName().equals("dev.fallingcloud.bettercubicchunks.server.gen.CubeScratchChunk"))
            return sections;
        drmd$postSlots = sections;
        return 0;
    }

    @Override public boolean drmd$unallocatedPostSlots() {
        return drmd$postSlots > 0 && drmd$expandedPost == null;
    }

    // The public API exposes writable slots. Once observed, this column's array
    // must stay identical for generation, promotion, serialization and BCC.
    @ModifyReturnValue(method = "getPostProcessingLists", at = @At("RETURN"), require = 1)
    private ShortList[] drmd$postProcessing(ShortList[] original) {
        if (original.length != 0 || drmd$postSlots == 0) return original;
        var slots = drmd$expandedPost;
        if (slots == null) {
            synchronized (this) {
                slots = drmd$expandedPost;
                if (slots == null) drmd$expandedPost = slots = new ShortList[drmd$postSlots];
            }
        }
        return slots;
    }
}
