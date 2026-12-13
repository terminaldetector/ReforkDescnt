package com.terminaldetector.drmd.mixin;

import net.minecraft.world.gen.noise.NoiseConfig;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The surface builder and the density router must use the same world's noise. */
@Mixin(targets = "net.minecraft.world.gen.surfacebuilder.MaterialRules$MaterialRuleContext")
public interface CoastNoiseAccessor {
    @Accessor("noiseConfig") NoiseConfig drmd$coastNoise();
}
