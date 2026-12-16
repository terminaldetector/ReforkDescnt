package com.terminaldetector.drmd.world.level;

import net.minecraft.util.math.Vec3d;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class LunarPatrolTest {
    private static Vec3d lowerApproach(double depth) {
        return new Vec3d(ArchonMoon.CENTER_X, ArchonMoon.CENTER_Y - ArchonMoon.RADIUS + depth, ArchonMoon.CENTER_Z);
    }

    @Test void exteriorUsesTheExistingBestiaryWithinTheRoundedShell() {
        assertTrue(LunarPatrol.inRange(lowerApproach(-95)));
        assertFalse(LunarPatrol.inRange(lowerApproach(-97)));
        assertTrue(LunarPatrol.districtRoster(lowerApproach(500)).isEmpty());
        assertFalse(LunarPatrol.inRange(lowerApproach(0).add(ArchonMoon.RADIUS, 0, 0)));
    }

    @Test void garrisonChangesAlongThePhysicalRoute() {
        assertTrue(LunarPatrol.districtRoster(lowerApproach(3000)).contains("jet"));
        assertTrue(LunarPatrol.districtRoster(lowerApproach(8000)).contains("drone_grav"));
        assertTrue(LunarPatrol.districtRoster(lowerApproach(16000)).contains("scanner"));
        assertTrue(LunarPatrol.districtRoster(lowerApproach(24000)).contains("drone_heavy_elite"));
        assertTrue(LunarPatrol.districtRoster(lowerApproach(29000)).contains("air_mine"));
        assertTrue(LunarPatrol.districtRoster(lowerApproach(29000)).contains("cube_guard"));
        assertTrue(LunarPatrol.districtRoster(lowerApproach(35000)).contains("reactor_keeper"));
    }

    @Test void flyersCanEnterTheShaftFromBothDirectionsAndSpreadInChambers() {
        var player=lowerApproach(3000);
        var above=LunarPatrol.candidate(player,0,1234,true).subtract(player);
        var below=LunarPatrol.candidate(player,2,1234,true).subtract(player);
        var lateral=LunarPatrol.candidate(player,1,1234,true).subtract(player);
        assertTrue(above.y>=28 && below.y<=-28);
        assertTrue(above.horizontalLength()<5 && below.horizontalLength()<5);
        assertTrue(lateral.horizontalLength()>=28);
        assertEquals(0,LunarPatrol.candidate(player,0,1234,false).y-player.y);
    }

    @Test void scaledGarrisonsFollowEachCubicBody() {
        for (var scale : PlanetScale.values()) {
            var moon = scale.moonBounds();
            var corner = new Vec3d(moon.maxX() - 1, moon.maxY(), moon.minZ() + 1);
            assertTrue(LunarPatrol.inRange(scale, corner.add(0, 96, 0)));
            assertFalse(LunarPatrol.inRange(scale, corner.add(0, 97, 0)));
            assertEquals(ArchonMoon.Layer.CRUST, LunarPatrol.district(scale, corner.add(0, -1, 0)));
            var centre = new Vec3d(ArchonMoon.CENTER_X, scale.moonCenterY(), ArchonMoon.CENTER_Z);
            assertEquals(ArchonMoon.Layer.REACTOR, LunarPatrol.district(scale, centre));
        }
    }
}
