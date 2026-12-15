package com.terminaldetector.drmd.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.terminaldetector.drmd.world.access.CubicAvailability;
import com.terminaldetector.drmd.world.compat.CubicUnloadReads;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.world.ChunkHolder;
import net.minecraft.server.world.ServerChunkLoadingManager;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkType;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;

/**
 * NeoForge removes the column type on unload before saving the proto column.
 * This makes the server wait for a fresh region read for each holder in turn.
 * Overlap a few of those reads at shutdown, retaining the original conversion,
 * join, full-chunk protection, save callbacks and both BCC flush barriers.
 */
@Mixin(ServerChunkLoadingManager.class)
abstract class CubicUnloadMixin implements CubicUnloadReads.Invalidator {
    @Shadow @Final private ServerWorld world;
    @Shadow @Final private Long2ObjectLinkedOpenHashMap<ChunkHolder> chunksToUnload;
    @Unique private volatile CubicUnloadReads<Optional<NbtCompound>> drmd$reads;
    @Unique private Chunk drmd$saving;

    @Inject(method="unloadChunks", at=@At("HEAD"))
    private void drmd$startReads(BooleanSupplier time, CallbackInfo ci) {
        if (!world.getServer().isRunning() && !Boolean.getBoolean("drmd.disableCubicUnloadReads")
                && CubicAvailability.onWorldThread(world)
                && CubicAvailability.backend(world) == CubicAvailability.Backend.NATIVE_CUBIC)
            drmd$reads = new CubicUnloadReads<>();
    }

    @Inject(method="unloadChunks", at=@At("RETURN"))
    private void drmd$finishReads(BooleanSupplier time, CallbackInfo ci) {
        var reads = drmd$reads;
        drmd$reads = null;
        if (reads != null && Boolean.getBoolean("drmd.cubicSaveStats"))
            System.getLogger("drmd.cubicSave").log(System.Logger.Level.INFO, reads.report());
    }

    @Override public void drmd$invalidateUnloadRead(long key) {
        var reads = drmd$reads;
        if (reads != null) reads.invalidate(key);
    }

    @WrapOperation(method="method_60440", at=@At(value="INVOKE",
            target="Lnet/minecraft/server/world/ServerChunkLoadingManager;save(Lnet/minecraft/world/chunk/Chunk;)Z"),
            require=1, allow=1)
    private boolean drmd$saveColumn(ServerChunkLoadingManager manager, Chunk chunk, Operation<Boolean> original) {
        if (drmd$reads == null) return original.call(manager,chunk);
        var previous = drmd$saving;
        drmd$saving = chunk;
        try {
            return original.call(manager,chunk);
        } finally {
            drmd$saving = previous;
            drmd$invalidateUnloadRead(chunk.getPos().toLong());
        }
    }

    @WrapOperation(method="isLevelChunk", at=@At(value="INVOKE",
            target="Lnet/minecraft/server/world/ServerChunkLoadingManager;getUpdatedChunkNbt(Lnet/minecraft/util/math/ChunkPos;)Ljava/util/concurrent/CompletableFuture;"),
            require=1, allow=1)
    private CompletableFuture<Optional<NbtCompound>> drmd$readAhead(ServerChunkLoadingManager manager,
            ChunkPos pos, Operation<CompletableFuture<Optional<NbtCompound>>> original) {
        var reads = drmd$reads;
        var current = drmd$saving;
        if (reads == null || current == null || !pos.equals(current.getPos())) return original.call(manager,pos);
        var result = reads.take(pos.toLong(),current);
        if (result == null) result = original.call(manager,pos);
        // Linked order approximates the ready task queue. Do not traverse the
        // entire backlog to find a writable column or start chunk generation.
        int scanned = 0;
        for (var holder : chunksToUnload.values()) {
            if (reads.full() || ++scanned > 32) break;
            if (!holder.isSavable()) continue;
            var next = holder.getLatest();
            if (next == null || !next.needsSaving() || next.getStatus().getChunkType() == ChunkType.LEVELCHUNK)
                continue;
            var key = next.getPos();
            try {
                reads.offer(key.toLong(),next,() -> original.call(manager,key));
            } catch (RuntimeException unavailable) {
                // A speculative failure must never abort the current save.
                break;
            }
        }
        return result;
    }
}
