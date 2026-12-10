package com.terminaldetector.drmd.mixin;

import net.minecraft.util.math.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.gen.Invoker;

/** The native 0.1.1 decoration region can read neighbouring cubes; only the owner may populate this room. */
@Pseudo
@Mixin(targets="dev.fallingcloud.bettercubicchunks.server.gen.CubeGenRegion", remap=false)
public interface NativeCubeFeatureOwner {
    @Invoker(value="ownsPosition", remap=false)
    boolean drmd$ownsFeature(BlockPos pos);
}
