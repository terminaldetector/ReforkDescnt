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
    private static final double SKY_HALF_ANGLE = Math.toRadians(5);
    private static final double DX = -ArchonMoon.CENTER_X;
    private static final double DY = 64 - ArchonMoon.CENTER_Y;
    private static final double DZ = -ArchonMoon.CENTER_Z;
    private static final double ARCHON_DISTANCE = Math.sqrt(DX*DX + DY*DY + DZ*DZ);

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
        double t = ramp(512, ContinuumAltitudeProfile.MOON_FAR_START, height);
        double ground = ARCHON_DISTANCE * Math.sin(SKY_HALF_ANGLE);
        return ground + (ArchonMoon.RADIUS - ground) * t;
    }

    static boolean square() { return DescentConfig.moonShape == DescentConfig.MoonShape.SQUARE; }

    /** The same intersection is used by the lunar surface and by objects passing behind it.
     * All rectangular generators have equal X and Z spans. Only the new ones have equal Y. */
    record Projection(double halfXZ, double halfY, double radius, boolean clipSphere) {
        boolean clipsBox() { return radius > Math.min(halfXZ, halfY); }
    }

    /** Older Archon terrain is spherical. Even a square sky icon must round off on approach. */
    static Projection archon(double eyeY, boolean square) {
        if (!square || ContinuumAltitudeProfile.earthRelativeHeight(eyeY) >= ContinuumAltitudeProfile.MOON_FAR_START) {
            double r = projectedRadius(eyeY);
            return new Projection(r, r, r, true);
        }
        double tangent = Math.tan(SKY_HALF_ANGLE);
        double h = ARCHON_DISTANCE * tangent / (1 + tangent);
        double r = h * Math.sqrt(3);
        double t = ramp(512, ContinuumAltitudeProfile.MOON_FAR_START, ContinuumAltitudeProfile.earthRelativeHeight(eyeY));
        h += (ArchonMoon.RADIUS - h) * t;
        return new Projection(h, h, r + (ArchonMoon.RADIUS - r) * t, true);
    }

    static Projection project(Box body, double eyeY, boolean square) {
        double half = (body.maxX - body.minX) * .5;
        double vertical = (body.maxY - body.minY) * .5;
        double x = body.minX + half, y = body.minY + vertical - 64, z = body.minZ + half;
        double baseline = Math.sqrt(x*x + y*y + z*z);
        double height = eyeY - 64;
        // The old lunar column starts at Y=4096, well below the modern approach band.
        double approachEnd = Math.min(ContinuumAltitudeProfile.MOON_APPROACH_START, body.minY - 64 - 640);
        double t = ramp(512, approachEnd, height);
        if (square) {
            double tangent = Math.tan(SKY_HALF_ANGLE);
            double ground = baseline * tangent / (1 + tangent);
            double h = ground + (half - ground) * t;
            double v = ground + (vertical - ground) * t;
            return new Projection(h, v, Math.sqrt(2*h*h + v*v), false);
        }

        double ground = baseline * Math.sin(SKY_HALF_ANGLE);
        double extent = Math.sqrt(2*half*half + vertical*vertical);
        if (half != vertical) {
            // Original Continuum is a 50 km wide slab only hundreds of blocks thick.
            // Showing its AABB from Earth produces a huge grey rectangle. Enclose the
            // small sky disc at first and converge to the original planes before landing.
            double outer = Math.max(vertical, ground * 1.25);
            return new Projection(half, outer + (vertical - outer)*t, ground + (extent - ground)*t, t < 1);
        }
        double corners = ramp(approachEnd, 9300, height);
        double radius = ground + (half - ground) * t + (extent - half) * corners;
        return new Projection(half, half, radius, corners < 1);
    }

    private static double ramp(double a, double b, double value) {
        double t = Math.clamp((value - a) / (b - a), 0, 1);
        return t * t * (3 - 2 * t);
    }
}
