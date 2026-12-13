package com.terminaldetector.drmd.client.sky;

import com.terminaldetector.drmd.world.level.ArchonMoon;
import com.terminaldetector.drmd.world.level.ContinuumAltitudeProfile;

/** One world-space terminator for all views of the fixed lunar body. */
record LunarLighting(float x, float y, float z, float daylight, float shadowOpacity, float transmission) {
    // The full Moon faces the Earth reference site. Its quadratures illuminate opposite sides.
    // Unlike vanilla's moving sprite, neither the phase axis nor the albedo follows the eye.
    private static final double DX = -ArchonMoon.CENTER_X;
    private static final double DY = ContinuumAltitudeProfile.EARTH_REFERENCE_Y - ArchonMoon.CENTER_Y;
    private static final double DZ = -ArchonMoon.CENTER_Z;
    private static final double XY = Math.hypot(DX, DY);
    private static final double DISTANCE = Math.hypot(XY, DZ);

    static LunarLighting sample(int phase, long lunarTime, double skyAngle, float air, float rain) {
        // Smooth the day boundary in server time, including the transition from 7 to 0.
        long time = Math.floorMod(lunarTime, 24000L);
        double offset = time < 2000 ? .5 * (ramp(0, 2000, time) - 1)
                : .5 * ramp(22000, 24000, time);
        double angle = (Math.floorMod(phase, 8) + offset) * (Math.PI / 4);
        double front = Math.cos(angle) / DISTANCE;
        double side = Math.sin(angle) / DISTANCE;
        float density = Math.clamp(air, 0f, 1f);
        float day = (float) ramp(-.2, .35, Math.cos(skyAngle * Math.PI * 2));
        float transmission = 1 - .85f * density * Math.clamp(rain, 0f, 1f);
        return new LunarLighting((float) (DX * (front + side * DZ / XY)),
                (float) (DY * (front + side * DZ / XY)), (float) (DZ * front - XY * side),
                density * day, 1 - density * (.75f + .25f * day), transmission);
    }

    /** A small angular image in the lower sky opens into the physical silhouette by +5000.
     * Keep the actual centre and parallax. This radius is for render/occultation only. */
    static double projectedRadius(double eyeY) {
        double height = ContinuumAltitudeProfile.earthRelativeHeight(eyeY);
        double t = ramp(128, ContinuumAltitudeProfile.MOON_FAR_START, height);
        return ArchonMoon.RADIUS * (.17 + .83 * t);
    }

    private static double ramp(double a, double b, double value) {
        double t = Math.clamp((value - a) / (b - a), 0, 1);
        return t * t * (3 - 2 * t);
    }
}
