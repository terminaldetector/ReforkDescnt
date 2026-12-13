package com.terminaldetector.drmd.cubic.mixin;

import dev.fallingcloud.bettercubicchunks.chunk.CubicColumnState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.BitSet;

/**
 * A HUGE column spans 33,730 sections. Most short-lived decoration columns
 * never set generated, full or dirty flags. Allocate the four masks on first
 * write. BCC 0.1.1 bounds access with sectionCount, never BitSet.size().
 * The status array, absolute section indices and serialized bits stay unchanged.
 */
@Mixin(value = CubicColumnState.class, remap = false)
public abstract class SparseColumnFlagsMixin {
    @Redirect(method = "<init>(II)V", at = @At(value = "NEW", target = "java/util/BitSet"),
            require = 4, allow = 4)
    private static BitSet drmd$lazySectionBits(int capacity) {
        return new BitSet(capacity > 4096 ? 0 : capacity);
    }
}
