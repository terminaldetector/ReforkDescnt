package com.terminaldetector.drmd.world.level;

import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

/** The same Earth-facing phase and world-space terminator for the sky, terrain and encounters. */
public final class LunarPhase {
    private LunarPhase() {}

    public static Vec3d sun(int phase, long lunarTime, double centerX, double centerY, double centerZ) {
        double dx = -centerX, dy = ContinuumAltitudeProfile.EARTH_REFERENCE_Y - centerY, dz = -centerZ;
        double xy = Math.hypot(dx, dy), distance = Math.hypot(xy, dz);
        long time = Math.floorMod(lunarTime, 24000L);
        // Minecraft changes the integer phase at dawn. Blend across that boundary on both sides.
        double offset = time < 2000 ? .5 * (ramp(time / 2000.) - 1) : .5 * ramp((time - 22000) / 2000.);
        double angle = (Math.floorMod(phase, 8) + offset) * Math.PI / 4;
        double front = Math.cos(angle) / distance, side = Math.sin(angle) / distance;
        return new Vec3d(dx * (front + side * dz / xy), dy * (front + side * dz / xy), dz * front - xy * side);
    }

    public static float illumination(World world, Vec3d position) {
        return illumination(ContinuumAltitudeProfile.moonBounds(world), position, world.getMoonPhase(), world.getLunarTime());
    }

    static float illumination(ContinuumAltitudeProfile.MoonBounds moon, Vec3d position, int phase, long time) {
        double x = .5 * (moon.minX() + moon.maxX()), y = .5 * (moon.minY() + moon.maxY());
        double z = .5 * (moon.minZ() + moon.maxZ());
        Vec3d normal = position.subtract(x, y, z).normalize();
        if (normal == Vec3d.ZERO) return 0;
        double exposure = normal.dotProduct(sun(phase, time, x, y, z));
        return (float) ramp((exposure + .05) / .85);
    }

    private static double ramp(double x) {
        double t = Math.clamp(x, 0, 1);
        return t * t * (3 - 2 * t);
    }
}
