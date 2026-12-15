package com.terminaldetector.drmd.mixin;

import com.terminaldetector.drmd.forge.loader.PlatformLoader;
import com.terminaldetector.drmd.world.compat.CubicScratchHeight;
import java.lang.invoke.MethodHandles;
import net.minecraft.world.chunk.ChunkSection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "dev.fallingcloud.bettercubicchunks.server.gen.CubeScratchChunk", remap = false)
public abstract class NativeCubeScratchHeightMixin {
    @Unique private static volatile CubicScratchHeight<ChunkSection> drmd$scratchHeight;
    @Unique private static volatile boolean drmd$heightChecked;

    @Inject(method = "getHighestFilledSectionIndex()I", at = @At("HEAD"), cancellable = true,
            require = 0, remap = false)
    private void drmd$highestGeneratedSection(CallbackInfoReturnable<Integer> cir) {
        if (!drmd$heightChecked) {
            var bcc = PlatformLoader.getInstance().getModContainer("bettercubicchunks").orElse(null);
            if (bcc != null) drmd$scratchHeight = CubicScratchHeight.bind(MethodHandles.lookup(),
                    bcc.version(), ChunkSection.class, ChunkSection::isEmpty);
            drmd$heightChecked = true;
        }
        if (drmd$scratchHeight == null) return;
        int highest = drmd$scratchHeight.highest(this);
        if (highest != CubicScratchHeight.UNAVAILABLE) cir.setReturnValue(highest);
    }
}
