package com.terminaldetector.drmd.world.compat;

import com.terminaldetector.drmd.DescentMod;
import com.terminaldetector.drmd.d6.D6ChunkPos;
import com.terminaldetector.drmd.world.access.CubicAvailability;
import net.minecraft.world.World;

import java.lang.reflect.Method;

/** Notify the bundled cubic LOD provider even when only a carved block entity's mask changed. */
public final class CubicTerrainEdits {
    private static volatile boolean failed;
    private CubicTerrainEdits() {}

    public static void changed(World world, D6ChunkPos cube) {
        if (failed || !CubicAvailability.onWorldThread(world) || !DistantHorizonsCompat.isPresent()
                || CubicAvailability.backend(world) != CubicAvailability.Backend.NATIVE_CUBIC) return;
        try {
            var method = NativeBridge.CHANGED;
            if (method != null) method.invoke(null, world, cube.x(), cube.y(), cube.z());
        } catch (ReflectiveOperationException | LinkageError failure) {
            failed = true;
            DescentMod.LOGGER.warn("Cubic DH terrain edit callback unavailable", failure);
        }
    }

    private static final class NativeBridge {
        private static final Method CHANGED = find();
        private static Method find() {
            try {
                return Class.forName("dev.fallingcloud.bettercubicchunks.compat.dh.DhHooks")
                        .getMethod("onCubeChanged", World.class, int.class, int.class, int.class);
            } catch (ReflectiveOperationException | LinkageError failure) {
                DescentMod.LOGGER.warn("Cubic DH terrain edit callback unavailable", failure);
                return null;
            }
        }
    }
}
