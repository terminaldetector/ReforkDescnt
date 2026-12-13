package com.terminaldetector.drmd.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.terminaldetector.drmd.world.access.CubicAvailability;
import com.terminaldetector.drmd.world.compat.NativeForcedColumns;
import net.minecraft.world.chunk.WorldChunk;
import net.minecraft.server.world.ServerWorld;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ServerWorld.class)
abstract class CubicForcedColumnMixin {
    // Vanilla discards the return value. Its synchronous column prefetch runs before
    // the forced ticket exists and has no Y information. In a cubic dimension let the
    // ticket and tracker schedule the column together, as BCC does for its viewers.
    @WrapOperation(method = "setChunkForced", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/world/ServerWorld;getChunk(II)Lnet/minecraft/world/chunk/WorldChunk;"),
            require = 1, allow = 1)
    private WorldChunk drmd$deferPrefetch(ServerWorld world, int x, int z, Operation<WorldChunk> original) {
        if (CubicAvailability.backend(world) == CubicAvailability.Backend.NATIVE_CUBIC) return null;
        return original.call(world, x, z);
    }

    @Inject(method = "setChunkForced", at = @At("RETURN"))
    private void drmd$trackColumn(int x, int z, boolean forced, CallbackInfoReturnable<Boolean> result) {
        if (result.getReturnValueZ()) NativeForcedColumns.changed((ServerWorld)(Object)this, x, z, forced);
    }
}
