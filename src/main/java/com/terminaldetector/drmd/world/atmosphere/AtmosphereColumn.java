package com.terminaldetector.drmd.world.atmosphere;

import com.terminaldetector.drmd.world.level.ContinuumAltitudeProfile;
import com.terminaldetector.drmd.world.level.WorldLevels;
import net.minecraft.world.World;

/** Vertical profile shared by flight prediction, server flight and client presentation. */
public final class AtmosphereColumn {
    public record Sample(double relativeHeight, float thinning, float vacuum, float cloudVisibility,
                         float airDrag, float thrustScale) {
        public float density() {
            return 0.58f * (1f - thinning) + 0.42f * (1f - vacuum);
        }
    }

    private AtmosphereColumn() {}

    public static boolean applies(World world) {
        return world.getRegistryKey().equals(World.OVERWORLD)
                && (ContinuumAltitudeProfile.applies(world)
                || WorldLevels.isLunarColumn(world));
    }

    public static Sample sampleContinuum(World world, double x, double y, double z) {
        var scale = com.terminaldetector.drmd.world.level.PlanetScale.of(world);
        return scale == null ? sampleContinuum(y, world.getTopY())
                : sample(-scale.depth(x, y, z), 0, world.getTopY());
    }

    public static Sample sampleContinuum(double y, int topY) {
        return sample(y, ContinuumAltitudeProfile.EARTH_REFERENCE_Y, topY);
    }

    public static Sample sample(double y, double surface, int topY) {
        double relative = y - surface;
        // Fit the optical column inside the saved world's vertical range.
        double depth = Math.max(1.0, Math.min(1152.0, (topY - surface) * 0.8));
        double height = relative / depth;
        float thin = ramp(height, 0.06, 0.44);
        float vacuum = ramp(height, 0.36, 1.0);
        float clouds = 1f - ramp(height, 0.44, 0.71);
        float pressure = 1f - ramp(relative, -128, -48);
        return new Sample(relative, thin, vacuum, clouds,
                1f + 0.35f * pressure - 0.55f * thin - 0.40f * vacuum,
                1f - 0.45f * pressure + 0.35f * thin + 0.45f * vacuum);
    }

    private static float ramp(double value, double from, double to) {
        double t = Math.max(0, Math.min(1, (value - from) / (to - from)));
        return (float) (t * t * (3 - 2 * t));
    }
}
