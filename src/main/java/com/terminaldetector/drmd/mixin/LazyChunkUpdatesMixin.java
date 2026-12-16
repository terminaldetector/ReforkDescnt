package com.terminaldetector.drmd.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.terminaldetector.drmd.world.compat.PendingBlockSections;
import it.unimi.dsi.fastutil.shorts.ShortSet;
import net.minecraft.server.world.ChunkHolder;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.HeightLimitView;
import net.minecraft.world.chunk.WorldChunk;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A single untouched Extreme holder would otherwise reserve 64,706 references.
 * Vanilla 1.21.1 only reads this array in markForBlockUpdate and flushUpdates.
 * A light-only flush skips the array until the first block update sets the pending flag.
 */
@Mixin(ChunkHolder.class)
public abstract class LazyChunkUpdatesMixin {
    @Shadow @Final private HeightLimitView world;
    @Shadow @Final @Mutable private ShortSet[] blockUpdatesBySection;
    @Shadow private boolean pendingBlockUpdates;
    @Unique private PendingBlockSections drmd$changed;

    @ModifyExpressionValue(method = "<init>", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/HeightLimitView;countVerticalSections()I"), require = 1, allow = 1)
    private int drmd$initialUpdateSlots(int sections) {
        return sections > 16_384 ? 0 : sections;
    }

    // After the non-ticking chunk guard, before the first array access. Both marks
    // and flushes run on the server thread. Keep the full, holder-owned array from
    // here on so vanilla section numbering, pending sets and broadcasts stay intact.
    @Inject(method = "markForBlockUpdate", at = @At(value = "FIELD", ordinal = 0,
            target = "Lnet/minecraft/server/world/ChunkHolder;blockUpdatesBySection:[Lit/unimi/dsi/fastutil/shorts/ShortSet;"),
            require = 1, allow = 1)
    private void drmd$ensureUpdateSlots(BlockPos pos, CallbackInfo ci, @Local(index = 3) int section) {
        if (blockUpdatesBySection.length == 0) {
            blockUpdatesBySection = new ShortSet[world.countVerticalSections()];
            drmd$changed = new PendingBlockSections();
        }
        if (drmd$changed != null) drmd$changed.mark(section);
    }

    // Both 1.21.1 loaders use slot 4 for the original section index. Its first
    // ILOAD is the loop condition, before any array reads. Keep vanilla's
    // packet construction, single-block / delta paths and block-entity updates.
    @ModifyVariable(method = "flushUpdates", at = @At(value = "LOAD", ordinal = 0),
            index = 4, require = 1, allow = 1)
    private int drmd$nextBlockSection(int index) {
        return drmd$changed == null ? index : drmd$changed.takeNext(index, blockUpdatesBySection.length);
    }

    // Vanilla clears its flag after the loop. A listener can mark a section
    // already visited during this broadcast. Preserve its fresh set for next tick.
    @Inject(method = "flushUpdates", at = @At("TAIL"), require = 1)
    private void drmd$keepNewMarks(WorldChunk chunk, CallbackInfo ci) {
        if (drmd$changed != null && drmd$changed.hasPending()) pendingBlockUpdates = true;
    }
}
