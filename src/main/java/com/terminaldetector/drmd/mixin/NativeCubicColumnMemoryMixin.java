package com.terminaldetector.drmd.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.terminaldetector.drmd.forge.loader.PlatformLoader;
import com.terminaldetector.drmd.world.compat.CubicSendWindow;
import com.terminaldetector.drmd.world.compat.CubicMissingMask;
import java.util.BitSet;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * In BCC 0.1.1 each scratch column allocates a status byte per section and
 * four full-length BitSets, even if the generation pass only needs palettes.
 * Keep the exact logical height. Only a writer ever needs a private status
 * array, and BitSet can grow on its first set(). No writable storage is shared.
 */
@Pseudo
@Mixin(targets="dev.fallingcloud.bettercubicchunks.chunk.CubicColumnState", remap=false)
public abstract class NativeCubicColumnMemoryMixin implements CubicMissingMask {
    @Shadow @Final private int sectionCount;
    @Shadow @Final @Mutable private byte[] status;
    @Unique private static volatile byte[] drmd$zeroStatus;
    @Unique private static volatile Boolean drmd$compact;

    @ModifyVariable(method="<init>(II)V", at=@At(value="LOAD", ordinal=1),
            argsOnly=true, index=2, require=0, remap=false)
    private int drmd$storageCapacity(int count) {
        // The first load assigned sectionCount. The remaining loads of this
        // argument supply just the byte array and the four BitSet capacities.
        if (count <= 16384 || count != sectionCount) return count;
        if (drmd$compact == null) {
            var mod=PlatformLoader.getInstance().getModContainer("bettercubicchunks").orElse(null);
            drmd$compact = mod != null && CubicSendWindow.BCC_VERSION.equals(mod.version());
            if (drmd$compact && Boolean.getBoolean("drmd.cubicColumnStats"))
                java.util.logging.Logger.getLogger("drmd").info("BCC deferred status arrays, sections="+count);
        }
        return drmd$compact ? 0 : count;
    }

    // statusSnapshot() and save() both clone the result. loadedCubeCount()
    // correctly returns zero by iterating an empty array without any redirect.
    @ModifyExpressionValue(method={"status","hasData","allGeneratedCubesLoadedAbove","save","statusSnapshot"},
            at=@At(value="FIELD",target="Ldev/fallingcloud/bettercubicchunks/chunk/CubicColumnState;status:[B"),
            require=0, remap=false)
    private byte[] drmd$readStatus(byte[] bytes) {
        if (bytes.length != 0) return bytes;
        var zeros=drmd$zeroStatus;
        if (zeros == null || zeros.length != sectionCount)
            drmd$zeroStatus = zeros = new byte[sectionCount];
        return zeros;
    }

    @Override
    public boolean drmd$copyMissing(BitSet result, int count) {
        if (!Boolean.TRUE.equals(drmd$compact) || count != sectionCount
                || status.length != 0 && status.length != count || !result.isEmpty()) return false;
        var zeros = drmd$zeroStatus;
        if (zeros == null || zeros.length != count) drmd$zeroStatus = zeros = new byte[count];
        CubicMissingMask.fill(result,count,status,zeros);
        return true;
    }

    @Inject(method={"setStatus","raiseStatus","load"},at=@At("HEAD"),require=0,remap=false)
    private void drmd$ownStatus(CallbackInfo ci) {
        if (status.length == 0) status = new byte[sectionCount];
    }
}
