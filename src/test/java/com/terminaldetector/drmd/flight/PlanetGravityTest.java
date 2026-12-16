package com.terminaldetector.drmd.flight;

import com.terminaldetector.drmd.world.gravity.GravityFields;
import com.terminaldetector.drmd.world.level.ContinuumAltitudeProfile;
import com.terminaldetector.drmd.world.level.PlanetScale;
import net.minecraft.util.math.Vec3d;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PlanetGravityTest {
    private static final double EPS = 1e-10;

    @Test void allPresetsPullInwardAcrossPolesEquatorAndObliqueFaces() {
        for (var scale : PlanetScale.values()) {
            Vec3d centre = new Vec3d(0, scale.earthCenterY(), 0);
            for (var axis : new Vec3d[]{new Vec3d(0,1,0), new Vec3d(1,0,0), new Vec3d(0,0,1),
                    new Vec3d(2,3,-6).normalize()}) {
                for (int sign : new int[]{1,-1}) {
                    var normal = axis.multiply(sign);
                    var surface = centre.add(normal.multiply(scale.earthRadius()));
                    var gravity = FlightEnvironment.planetPull(scale, surface);
                    assertEquals(0, gravity.add(normal).length(), EPS);
                    var thinning = surface.add(normal.multiply(ContinuumAltitudeProfile.END_START - 256));
                    assertEquals(-.5, FlightEnvironment.planetPull(scale, thinning).dotProduct(normal), EPS);
                    var vacuum = surface.add(normal.multiply(ContinuumAltitudeProfile.END_START + 1));
                    assertEquals(Vec3d.ZERO, FlightEnvironment.planetPull(scale, vacuum));
                }
            }
        }
    }

    @Test void noWorldAxisBiasAtCoreOrDuringLunarApproach() {
        for (var scale : PlanetScale.values()) {
            var centre = new Vec3d(0, scale.earthCenterY(), 0);
            assertEquals(Vec3d.ZERO, FlightEnvironment.planetPull(scale, centre));
            assertEquals(.001, FlightEnvironment.planetPull(scale, centre.add(0, -.001, 0)).y, EPS);
            assertEquals(-.001, FlightEnvironment.planetPull(scale, centre.add(0, .001, 0)).y, EPS);
            var approach = new Vec3d(0, ContinuumAltitudeProfile.MOON_APPROACH_START, 0);
            assertEquals(Vec3d.ZERO, FlightEnvironment.planetPull(scale, approach));
            assertEquals(Vec3d.ZERO, FlightEnvironment.planetPull(scale, new Vec3d(Double.NaN, 64, 0)));
        }
    }

    @Test void pilotRampUsesOneScaledVectorAndFieldOverridesDoNotStackAxes() {
        var ambient = new Vec3d(-.5, 0, 0);
        var field = new GravityFields.Sample(new Vec3d(0,0,1), .5f, 1f, "local", null);
        var pilot = FlightEnvironment.pilotImpulse(ambient, null, false, 2, 10, .4, .05);
        assertEquals(0, pilot.distanceTo(new Vec3d(-.15,0,0)), EPS);
        var local = FlightEnvironment.pilotImpulse(ambient, field, false, 2, 10, .4, .05);
        assertEquals(0, local.distanceTo(new Vec3d(0,0,.2875)), EPS);
        var pyro = FlightEnvironment.pilotImpulse(ambient, field, true, 2, 10, .4, .05);
        assertEquals(0, pyro.distanceTo(new Vec3d(-.0125,0,0)), EPS);
        var vacuum = FlightEnvironment.pilotImpulse(Vec3d.ZERO, field, false, 2, 10, .4, .05);
        assertEquals(Vec3d.ZERO, vacuum);
        var legacy = FlightEnvironment.pilotImpulse(new Vec3d(0,-1,0), null, false, 2, 10, .4, .05);
        assertEquals(0, legacy.distanceTo(new Vec3d(0,-.3,0)), EPS);
    }
}
