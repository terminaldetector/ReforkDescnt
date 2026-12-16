package com.terminaldetector.drmd.world.gravity;

import net.minecraft.util.math.Vec3d;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PlanetWalkingTest {
    @Test void smallTiltsKeepNativeWalkingAndHysteresisPreventsRepeatedRemounts() {
        assertNull(PlanetWalking.up(new Vec3d(0,-1,0), null));
        assertNull(PlanetWalking.up(new Vec3d(.04,-1,0).normalize(), null));
        var entered = PlanetWalking.up(new Vec3d(-.25,-1,0).normalize(), null);
        assertNotNull(entered);
        assertSame(entered, PlanetWalking.up(new Vec3d(-.251,-1,0).normalize(), entered));
        var boundary = new Vec3d(-.17,-1,0).normalize();
        assertNull(PlanetWalking.up(boundary, null));
        assertNotNull(PlanetWalking.up(boundary, entered));
        assertNull(PlanetWalking.up(new Vec3d(-.1,-1,0).normalize(), entered));
    }

    @Test void wallCeilingAndMoonUseAnOutwardStandingNormal() {
        var wall = PlanetWalking.up(new Vec3d(-1, .0001, 0).normalize(), null);
        assertEquals(new Vec3d(1,0,0), wall);
        assertNotNull(LocalSurfaceMotion.cardinalUp(wall));
        assertEquals(new Vec3d(0,-1,0), PlanetWalking.up(new Vec3d(0,1,0), wall));
        assertEquals(new Vec3d(0,1,0), PlanetWalking.up(new Vec3d(0,-1.0/6,0), null));
        var tilt = new Vec3d(1,-2,3).normalize();
        assertEquals(-1, PlanetWalking.up(tilt, null).dotProduct(tilt), 1e-12);
    }

    @Test void vacuumAndInvalidForcesCannotClaimWalking() {
        assertNull(PlanetWalking.up(Vec3d.ZERO, null));
        assertNull(PlanetWalking.up(new Vec3d(.01,0,0), new Vec3d(1,0,0)));
        assertNull(PlanetWalking.up(new Vec3d(0, Double.NaN, 0), null));
        assertNull(PlanetWalking.up(new Vec3d(1, 0, Double.POSITIVE_INFINITY), null));
    }
}
