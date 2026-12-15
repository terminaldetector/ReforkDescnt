package com.terminaldetector.drmd.mixin;

import com.terminaldetector.drmd.world.compat.CubicUnloadReads;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.storage.VersionedChunkStorage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.concurrent.CompletableFuture;

/** Invalidate both before and after dispatch so that even an intervening
 * third-party save via ChunkStorage cannot leave an old probe available. */
@Mixin(VersionedChunkStorage.class)
abstract class CubicUnloadWriteMixin {
    @Inject(method="setNbt", at={@At("HEAD"), @At("RETURN")}, require=1)
    private void drmd$invalidateRead(ChunkPos pos, NbtCompound data,
                                     CallbackInfoReturnable<CompletableFuture<Void>> ci) {
        if (this instanceof CubicUnloadReads.Invalidator owner) owner.drmd$invalidateUnloadRead(pos.toLong());
    }
}
