package com.terminaldetector.drmd.cubic.mixin;

import dev.fallingcloud.bettercubicchunks.BetterCubicChunks;
import dev.fallingcloud.bettercubicchunks.server.CubicServerLevel;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.concurrent.locks.LockSupport;

/** A synchronous save stops the very world tick that would release BCC's chunk holder references. */
@Mixin(value = CubicServerLevel.class, remap = false)
public abstract class CubicSaveCompletionMixin {
    @Shadow @Final private Long2ObjectOpenHashMap<?> inFlight;
    @Shadow @Final private ServerLevel level;
    @Shadow private boolean closed;
    @Shadow private void applyCompleted(long budgetNanos) { throw new AssertionError(); }

    @Inject(method = "saveAll(Z)V", at = @At("HEAD"), require = 1)
    private void drmd$completeBeforeSnapshot(boolean flush, CallbackInfo ci) {
        if (!flush || closed || inFlight.isEmpty() || !level.getServer().isSameThread()) return;

        // Apply submitted jobs before the dirty snapshot. Only poll chunk dependencies (including
        // lighting). Running a whole tick or advancing the streaming scheduler could add more work.
        long start = System.nanoTime();
        int initial = inFlight.size();
        var chunks = level.getChunkSource();
        while (!inFlight.isEmpty()) {
            applyCompleted(1_000_000L);
            if (inFlight.isEmpty()) break;
            // A failed worker must never produce a falsely successful save or an endless spin.
            if (System.nanoTime() - start > 30_000_000_000L || Thread.currentThread().isInterrupted())
                throw new IllegalStateException("Cubic save blocked by " + inFlight.size() + " unfinished jobs");
            if (!chunks.pollTask()) LockSupport.parkNanos(100_000L);
        }
        BetterCubicChunks.LOGGER.info("Cubic flush completed before snapshot: initial={}, remaining={}, elapsedUs={}",
                initial, inFlight.size(), (System.nanoTime() - start) / 1000);
    }
}
