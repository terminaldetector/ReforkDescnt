package com.terminaldetector.drmd.mixin;

import com.terminaldetector.drmd.world.compat.SkySectionIndex;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.chunk.ChunkProvider;
import net.minecraft.world.chunk.light.ChunkLightProvider;
import net.minecraft.world.chunk.light.ChunkSkyLightProvider;
import net.minecraft.world.chunk.ChunkToNibbleArrayMap;
import net.minecraft.world.chunk.light.LightStorage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Keep the vanilla border tests, light values, and propagation into every resident section.
 * The two scans below can otherwise walk 64K missing sections per border block. */
@Mixin(ChunkSkyLightProvider.class)
public abstract class HighWorldSkylightMixin<M extends ChunkToNibbleArrayMap<M>, S extends LightStorage<M>>
        extends ChunkLightProvider<M, S> {
    protected HighWorldSkylightMixin(ChunkProvider provider, S storage) { super(provider, storage); }

    @Inject(method = "getNumberOfSectionsBelowPos", cancellable = true, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/chunk/light/SkyLightStorage;hasSection(J)Z", ordinal = 0))
    private void drmd$sourceGap(long pos, CallbackInfoReturnable<Integer> ci) {
        var access = (SkySectionIndex.Access) lightStorage;
        var index = access.drmd$skyColumns();
        if (index != null) ci.setReturnValue(index.gap(BlockPos.unpackLongX(pos) >> 4,
                BlockPos.unpackLongY(pos) >> 4, BlockPos.unpackLongZ(pos) >> 4, access.drmd$skyMinimum()));
    }

    @Inject(method = "method_51587", cancellable = true, at = @At("HEAD"))
    private void drmd$skipVacuum(long pos, Direction direction, int value, boolean increase, int count,
                                 CallbackInfo ci) {
        if (count < 32) return;
        var index = ((SkySectionIndex.Access) lightStorage).drmd$skyColumns();
        int start = BlockPos.unpackLongY(pos) >> 4;
        if (index != null && index.gap(BlockPos.unpackLongX(pos) >> 4, start,
                BlockPos.unpackLongZ(pos) >> 4, start - count) == count) ci.cancel();
    }
}
