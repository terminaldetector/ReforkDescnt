package com.terminaldetector.drmd.world.compat;

import com.terminaldetector.drmd.forge.loader.PlatformLoader;
import com.terminaldetector.drmd.world.level.PlanetScale;
import net.minecraft.world.World;

/** One-time binding. No class from either optional mod enters a mixin signature. */
public final class CubicDhQueueAccess {
    private CubicDhQueueAccess() {}

    public static CubicDhRequestOrder bind(Object level, Object generator) {
        if (level == null || Boolean.getBoolean("drmd.disableCubicDhPriority")) return null;
        if (generator != null && !generator.getClass().getName().equals(
                "dev.fallingcloud.bettercubicchunks.compat.dh.cubic.BccCubicDhWorldGenerator")) return null;
        try {
            var loader = PlatformLoader.getInstance();
            var bcc = loader.getModContainer("bettercubicchunks").orElse(null);
            var dh = loader.getModContainer("distanthorizons").orElse(null);
            if (bcc == null || !CubicSendWindow.BCC_VERSION.equals(bcc.version())
                    || dh == null || !"3.3.4+cubic.1".equals(dh.version())) return null;
            Object wrapper = level.getClass().getMethod("getLevelWrapper").invoke(level);
            Object raw = wrapper.getClass().getMethod("getWrappedMcObject").invoke(wrapper);
            if (!(raw instanceof World world) || PlanetScale.of(world) == null) return null;
            if (Boolean.getBoolean("drmd.cubicDhStats")) {
                System.getLogger("drmd.cubicDh").log(System.Logger.Level.INFO,
                        "DH surface priority active on " + (generator == null ? "retrieval" : "generation"));
            }
            return new CubicDhRequestOrder();
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            return null;
        }
    }
}
