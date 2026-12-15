package com.terminaldetector.drmd.client.sky;

import net.minecraft.util.math.Box;
import com.terminaldetector.drmd.client.config.DescentConfig;
import com.terminaldetector.drmd.world.level.ArchonMoon;
import com.terminaldetector.drmd.world.level.LunarPhase;
import com.terminaldetector.drmd.world.level.ContinuumAltitudeProfile;

/** One world-space terminator for all views of the fixed lunar body. */
record LunarLighting(float x, float y, float z, float daylight, float shadowOpacity, float transmission) {
    // The full Moon faces the Earth reference site. Its quadratures illuminate opposite sides.
    // Unlike vanilla's moving sprite, neither the phase axis nor the albedo follows the eye.
    private static final double DX = -ArchonMoon.CENTER_X;
    private static final double DY = 64 - ArchonMoon.CENTER_Y;
    private static final double DZ = -ArchonMoon.CENTER_Z;

    static LunarLighting sample(int phase, long lunarTime, double skyAngle, float air, float rain) {
        return sample(phase, lunarTime, skyAngle, air, rain, null);
    }

    static LunarLighting sample(int phase, long lunarTime, double skyAngle, float air, float rain, Box moon) {
        double dx = moon == null ? DX : -.5 * (moon.minX + moon.maxX);
        double dy = moon == null ? DY : 64 - .5 * (moon.minY + moon.maxY);
        double dz = moon == null ? DZ : -.5 * (moon.minZ + moon.maxZ);
        var sun = LunarPhase.sun(phase, lunarTime, -dx, 64-dy, -dz);
        float density = Math.clamp(air, 0f, 1f);
        float day = (float) ramp(-.2, .35, Math.cos(skyAngle * Math.PI * 2));
        float transmission = 1 - .85f * density * Math.clamp(rain, 0f, 1f);
        return new LunarLighting((float)sun.x, (float)sun.y, (float)sun.z,
                density * day, 1 - density * (.75f + .25f * day), transmission);
    }

    /** A small angular image in the lower sky opens into the physical silhouette by +5000.
     * Keep the actual centre and parallax. This radius is for render/occultation only. */
    static double projectedRadius(double eyeY) {
        double height = ContinuumAltitudeProfile.earthRelativeHeight(eyeY);
        double t = ramp(128, ContinuumAltitudeProfile.MOON_FAR_START, height);
        return ArchonMoon.RADIUS * (.17 + .83 * t);
    }

    /** Apparent half-angle is five degrees at the Earth datum. During ascent the
     * sphere first touches the six faces, then grows to enclose every corner.
     * The shader intersects it with the physical cube, never inflating terrain. */
    static double squareHalf(Box moon, double eyeY) {
        double physical = (moon.maxX - moon.minX) * .5;
        double tangent = Math.tan(Math.toRadians(5));
        double ground = (moon.minY + physical - 64) * tangent / (1 + tangent);
        double t = ramp(512, ContinuumAltitudeProfile.MOON_APPROACH_START, eyeY - 64);
        return ground + (physical - ground) * t;
    }

    static boolean square() { return DescentConfig.moonShape == DescentConfig.MoonShape.SQUARE; }

    static double projectedRadius(Box moon, double eyeY) {
        double half = (moon.maxX - moon.minX) * .5;
        double ground = (moon.minY + half - 64) * Math.sin(Math.toRadians(5));
        double height = eyeY - 64;
        double approach = ramp(512, ContinuumAltitudeProfile.MOON_APPROACH_START, height);
        double corners = ramp(ContinuumAltitudeProfile.MOON_APPROACH_START, 9300, height);
        return ground + (half - ground) * approach + half * (Math.sqrt(3) - 1) * corners;
    }

    private static double ramp(double a, double b, double value) {
        double t = Math.clamp((value - a) / (b - a), 0, 1);
        return t * t * (3 - 2 * t);
    }
}
