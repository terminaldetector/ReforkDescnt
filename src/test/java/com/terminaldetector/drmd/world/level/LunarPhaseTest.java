package com.terminaldetector.drmd.world.level;

import net.minecraft.util.math.Vec3d;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class LunarPhaseTest {
    @Test void allScalesShareAnEarthFacingTerminator() {
        for (var scale : PlanetScale.values()) {
            var moon = scale.moonBounds();
            var nadir = new Vec3d(ArchonMoon.CENTER_X, moon.minY(), ArchonMoon.CENTER_Z);
            assertEquals(1, LunarPhase.illumination(moon, nadir, 0, 6000), 1e-5);
            assertEquals(0, LunarPhase.illumination(moon, nadir, 4, 6000), 1e-5);
            var north = nadir.add(0,0,-scale.moonEdge() * .35);
            var south = nadir.add(0,0,scale.moonEdge() * .35);
            assertTrue(LunarPhase.illumination(moon, north, 2, 6000) > .6);
            assertEquals(0, LunarPhase.illumination(moon, south, 2, 6000), 1e-5);
            assertTrue(LunarPhase.illumination(moon, south, 6, 6000) > .6);
            assertEquals(0, LunarPhase.illumination(moon, north, 6, 6000), 1e-5);
        }
    }

    @Test void dawnWrapIsContinuous() {
        for (int phase=0; phase<8; phase++) {
            var last = LunarPhase.sun(phase,23999,2048,45064,0);
            var next = LunarPhase.sun((phase+1)%8,24000,2048,45064,0);
            assertTrue(last.distanceTo(next) < 1e-5);
        }
    }
}
