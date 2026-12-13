package com.terminaldetector.drmd.mixin;

import com.terminaldetector.drmd.DescentMod;
import com.terminaldetector.drmd.world.access.CubicAvailability;
import com.terminaldetector.drmd.world.compat.CubicSaveAccess;
import net.minecraft.server.world.ServerChunkLoadingManager;
import net.minecraft.server.world.ServerWorld;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.function.BooleanSupplier;

/** A worker can finish while the owner thread waits for the very generation reference
 * which that completion releases. Keep vanilla's managed wait and readiness predicate. */
@Mixin(ServerChunkLoadingManager.class)
abstract class CubicSaveMixin {
    @Shadow @Final private ServerWorld world;
    @Unique private CubicSaveAccess drmd$dirtyDuringFlush;

    @ModifyArg(method = "method_20584", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/util/thread/ThreadExecutor;runTasks(Ljava/util/function/BooleanSupplier;)V"),
            index = 0, require = 1, allow = 1)
    private BooleanSupplier drmd$applyDuringSave(BooleanSupplier ready) {
        if (ready.getAsBoolean()) return ready;
        var cubes = CubicAvailability.saveAccess(world);
        if (cubes == null) return ready;
        return () -> {
            if (ready.getAsBoolean()) return true;
            if (cubes.drmd$applyReadyCubes()) drmd$dirtyDuringFlush = cubes;
            return ready.getAsBoolean();
        };
    }

    // BCC normally flushes at HEAD. Completions applied during the wait may have
    // dirtied an already visited neighbour. Synchronize those writes before success.
    @Inject(method = "save(Z)V", at = @At("RETURN"))
    private void drmd$finishCubeWrites(boolean flush, CallbackInfo ci) {
        if (!flush || drmd$dirtyDuringFlush == null) return;
        drmd$dirtyDuringFlush.drmd$flushAppliedCubes();
        drmd$dirtyDuringFlush = null;
        DescentMod.LOGGER.debug("Flushed cube completions processed during synchronous save");
    }
}
