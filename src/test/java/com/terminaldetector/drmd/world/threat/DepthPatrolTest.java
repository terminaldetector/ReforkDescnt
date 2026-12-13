package com.terminaldetector.drmd.world.threat;

import com.terminaldetector.drmd.world.level.PlanetDepth;
import com.terminaldetector.drmd.world.level.PlanetGeology.Zone;
import com.terminaldetector.drmd.world.level.PlanetScale;
import net.minecraft.util.math.Vec3d;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import static com.terminaldetector.drmd.world.threat.DepthPatrol.Unit.*;
import static org.junit.jupiter.api.Assertions.*;

class DepthPatrolTest {
    @Test void bandsUseTheOuterSphereAndIncludeTheCentreAtEveryScale() {
        int[] thresholds = {0, 1_000, 4_000, 12_000, 32_000, 112_000};
        for (var scale : PlanetScale.values()) {
            int centre = scale.earthCenterY();
            assertEquals(Zone.CORE, PlanetDepth.at(scale, 0, centre, 0));
            for (int i = 0; i < thresholds.length; i++) {
                double radius = scale.earthRadius() * (128_000.0 - thresholds[i]) / 128_000.0;
                Zone expected = Zone.values()[i];
                assertEquals(expected, PlanetDepth.at(scale, 0, centre + radius, 0));
                assertEquals(expected, PlanetDepth.at(scale, radius, centre, 0));
                assertEquals(expected, PlanetDepth.at(scale, 0, centre, -radius));
                assertEquals(expected, PlanetDepth.at(scale, 0, centre - radius, 0));
                assertEquals(i == 0 ? null : Zone.values()[i - 1], PlanetDepth.at(scale, radius + .25, centre, 0));
            }
        }
    }

    @Test void legacyProfilesMoonAndInvalidCoordinatesCannotClaimEarthSalvage() {
        assertNull(PlanetDepth.at(null, 0, -40_000, 0));
        for (var scale : PlanetScale.values()) {
            assertNull(PlanetDepth.at(scale, 0, scale.moonCenterY(), 0));
            assertNull(PlanetDepth.at(scale, 0, Double.NaN, 0));
            assertNull(PlanetDepth.at(scale, Double.NEGATIVE_INFINITY, 0, 0));
        }
    }

    @Test void sensorsAndSalvageProgressWithoutChangingTimedReconIdentities() {
        int range = 0, chance = 0;
        for (var zone : Zone.values()) {
            assertTrue(DepthPatrol.sensorRange(zone) > range);
            assertTrue(DepthPatrol.salvageChance(zone) > chance);
            range = DepthPatrol.sensorRange(zone);
            chance = DepthPatrol.salvageChance(zone);
            assertTrue(range <= 96 && chance < 100);
            assertEquals(REPAIR, DepthPatrol.choose(zone,true,false,0,true));
            assertEquals(ORB, DepthPatrol.choose(zone,false,true,0,true));
        }
    }

    @Test void ordinaryPatrolSelectsAPairThatFitsTheRoom() {
        assertEquals(ORB, DepthPatrol.choose(Zone.SURFACE,false,false,1,true));
        assertEquals(REPAIR, DepthPatrol.choose(Zone.INDUSTRY,false,false,1,false));
        assertEquals(INTERCEPTOR, DepthPatrol.choose(Zone.RESEARCH,false,false,0,true));
        for (var zone : new Zone[] {Zone.FORTRESS, Zone.ENERGY, Zone.CORE}) {
            assertEquals(JET, DepthPatrol.choose(zone,false,false,0,true));
            assertEquals(INTERCEPTOR, DepthPatrol.choose(zone,false,false,0,false));
            assertEquals(REPAIR, DepthPatrol.choose(zone,false,false,1,true));
        }
    }

    @Test void wingmanTriesAllSixAxesInsideExistingRepairRange() {
        var leader = new Vec3d(32, -4096, 0);
        var origin = leader.add(-32,0,0);
        var offsets = new HashSet<Vec3d>();
        for (int i = 0; i < 6; i++) {
            var point = DepthPatrol.pairedCandidate(origin, leader, i, Integer.MIN_VALUE);
            assertTrue(point.distanceTo(leader) <= 500.0 / 80);
            assertTrue(offsets.add(point.subtract(leader)));
        }
        assertEquals(DepthPatrol.candidate(origin,7,1),DepthPatrol.pairedCandidate(origin,leader,7,1));
    }

    @Test void eachProbeBudgetCoversBothShaftDirectionsAndFlatGalleries() {
        var origin = new Vec3d(-16.2, -110_028.5, 99.3);
        var unique = new HashSet<Vec3d>();
        for (int first = 0; first < 64; first += 8) {
            int up = 0, down = 0, flat = 0;
            for (int i = first; i < first + 8; ++i) {
                var at = DepthPatrol.candidate(origin, i, Integer.MIN_VALUE);
                assertTrue(unique.add(at));
                assertTrue(at.distanceTo(origin) > 24 && at.distanceTo(origin) < 60);
                if (at.x == origin.x && at.z == origin.z) {
                    if (at.y > origin.y) up++; else down++;
                }
                if (at.y == origin.y) flat++;
            }
            assertEquals(1, up);
            assertEquals(1, down);
            assertEquals(4, flat);
        }
    }
}
