package com.terminaldetector.drmd.mixin;

import net.minecraft.world.biome.source.BiomeAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Vanilla already synchronises a hashed seed for biome selection. Never transmit the world seed. */
@Mixin(BiomeAccess.class)
public interface WeatherSeedAccessor {
    @Accessor("seed") long drmd$weatherSeed();
}
