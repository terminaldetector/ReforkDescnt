package com.terminaldetector.drmd.mixin;

import com.terminaldetector.drmd.world.contraption.StemCollapse;
import net.minecraft.block.Block;
import com.terminaldetector.drmd.world.contraption.SupportLossQueue;
import net.minecraft.block.BlockState;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraft.world.chunk.WorldChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Forge and NeoForge both defer this notification until the block write is committed.
 * Hook the call site: generation also calls ServerWorld.onBlockChanged directly for POIs. */
@Mixin(World.class)
public abstract class SupportLossMixin {
    @Inject(method = "markAndNotifyBlock", at = @At("HEAD"), require = 1)
    private void drmd$beforePlantUpdates(BlockPos pos, WorldChunk chunk, BlockState previous, BlockState next,
                                        int flags, int depth, CallbackInfo ci) {
        if ((Object) this instanceof ServerWorld world && (flags & Block.FORCE_STATE) == 0
                && !previous.isAir() && previous != next && (next.isAir() || next.isReplaceable())
                && !world.restoringBlockSnapshots && world.getServer().isOnThread() && world.getServer().getTicks() > 0)
            StemCollapse.beforeRemoval(world, pos, previous);
    }

    @Inject(method = "markAndNotifyBlock", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/World;onBlockChanged(Lnet/minecraft/util/math/BlockPos;Lnet/minecraft/block/BlockState;Lnet/minecraft/block/BlockState;)V"),
            require = 1, allow = 1)
    private void drmd$lostSupport(BlockPos pos, WorldChunk chunk, BlockState previous, BlockState next,
                                 int flags, int depth, CallbackInfo ci) {
        if (!((Object) this instanceof ServerWorld world) || previous == next
                || !world.getServer().isOnThread() || world.getServer().getTicks() == 0) return;
        // A rebuilt support or changed contact shape can invalidate a multi-tick search.
        // Leave the common placement path free of chunk lookups and queue allocations.
        if (world.restoringBlockSnapshots || previous.isAir() || previous.isReplaceable()
                || !(next.isAir() || next.isReplaceable())) {
            SupportLossQueue.replaced(world, pos, previous, next);
            return;
        }

        // A committed write may precede FULL residency in native cubic worlds.
        // Keep the cut. The queue waits for loaded neighbours and never requests a ticket.
        SupportLossQueue.removed(world, pos.toImmutable(), previous);
    }
}
