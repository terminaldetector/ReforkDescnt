package com.terminaldetector.drmd.world.gravity;

import com.terminaldetector.drmd.world.level.ContinuumAltitudeProfile;
import net.minecraft.util.math.Vec3d;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MoonGravityTest {
    private static final ContinuumAltitudeProfile.MoonBounds MOON = ContinuumAltitudeProfile.moonBounds(true);
    private static final int LOW = MOON.minY();
    private static final int TOP = MOON.maxY();
    private static final int WEST = MOON.minX();
    private static final int EAST = MOON.maxX();
    private static final int NORTH = MOON.minZ();
    private static final int SOUTH = MOON.maxZ();
    private static final double MID_Y = (LOW + TOP) / 2.0;
    private static final double MID_X = (WEST + EAST) / 2.0;

    @Test
    void allSixAxialPointsPullInwardAtOneSixthStrength() {
        assertEquals(70_000, TOP - LOW);
        assertEquals(70_000, EAST - WEST);
        assertEquals(70_000, SOUTH - NORTH);
        assertPull(new Vec3d(1, 0, 0), WEST, MID_Y, 0);
        assertPull(new Vec3d(-1, 0, 0), EAST, MID_Y, 0);
        assertPull(new Vec3d(0, 1, 0), MID_X, LOW, 0);
        assertPull(new Vec3d(0, -1, 0), MID_X, TOP, 0);
        assertPull(new Vec3d(0, 0, 1), MID_X, MID_Y, NORTH);
        assertPull(new Vec3d(0, 0, -1), MID_X, MID_Y, SOUTH);
    }

    @Test
    void radialSurfacePullFadesIntoSpaceAndLeavesCornersEmpty() {
        double diagonal = (TOP - LOW) / 2.0 / Math.sqrt(2);
        var pull = pull(MID_X - diagonal, MID_Y - diagonal, 0);
        assertEquals(1.0 / 6, pull.length(), 1e-12);
        assertEquals(pull.x, pull.y, 1e-12);
        assertTrue(pull.x > 0);
        assertEquals(Vec3d.ZERO, pull(WEST, LOW, 0));
        assertEquals(1.0 / 12, pull(WEST - 256, MID_Y, 0).length(), 1e-12);
        assertTrue(pull(WEST - 511, MID_Y, 0).length() < 1e-5);
        assertEquals(Vec3d.ZERO, pull(WEST - 512, MID_Y, 0));
        assertEquals(Vec3d.ZERO, pull(MID_X, 5_000, 0));
        assertEquals(Vec3d.ZERO, pull(Double.NaN, MID_Y, 0));
    }

    @Test
    void thinnerContinuumSaveRetainsItsOwnTopFace() {
        var oldMoon = ContinuumAltitudeProfile.moonBounds(false);
        var oldTopPull = MoonGravity.relativePull(new Vec3d(MID_X, oldMoon.maxY(), 0), oldMoon);
        assertEquals(1.0 / 6, oldTopPull.length(), 1e-12);
        assertEquals(-1.0 / 6, oldTopPull.y, 1e-12);
        assertEquals(Vec3d.ZERO, MoonGravity.relativePull(new Vec3d(WEST, MID_Y, 0), oldMoon));
        assertEquals(Vec3d.ZERO, pull(MID_X, MID_Y, 0));
    }

    @Test
    void deepCavesKeepWeakerPullTowardTheCentre() {
        var pullFromEast = pull(MID_X + 17_500, MID_Y, 0);
        var pullFromBelow = pull(MID_X, MID_Y - 17_500, 0);
        assertEquals(new Vec3d(-1.0 / 12, 0, 0), pullFromEast);
        assertEquals(new Vec3d(0, 1.0 / 12, 0), pullFromBelow);
    }

    private static void assertPull(Vec3d direction, double x, double y, double z) {
        Vec3d force = pull(x, y, z);
        assertEquals(1.0 / 6, force.length(), 1e-12);
        assertEquals(1.0 / 6, force.dotProduct(direction), 1e-12);
    }

    private static Vec3d pull(double x, double y, double z) {
        return MoonGravity.relativePull(new Vec3d(x, y, z), MOON);
    }
}
