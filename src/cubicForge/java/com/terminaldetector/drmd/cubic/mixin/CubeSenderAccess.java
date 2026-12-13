package com.terminaldetector.drmd.cubic.mixin;

import dev.fallingcloud.bettercubicchunks.server.PlayerCubeSender;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = PlayerCubeSender.class, remap = false)
public interface CubeSenderAccess {
    @Accessor("sent") LongOpenHashSet drmd$sentCubes();
}
