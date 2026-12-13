package com.terminaldetector.drmd.world.portal.mirror;

import net.minecraft.block.BlockState;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import org.jetbrains.annotations.Nullable;

/** Optical contact on a reflective block. */
public interface ReflectiveBlock {
    /** A fixed plane exists only for a single-sided mirror. */
    default @Nullable Vec3d getReflectionNormal(BlockState state) { return null; }

    /** Null means the struck face is uncoated. Single-plane mirrors keep their stored normal. */
    default @Nullable Vec3d getReflectionNormal(BlockState state, Direction side) {
        return getReflectionNormal(state);
    }
}
