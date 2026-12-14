package com.terminaldetector.drmd.client.planet;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class DhTerrainCoverageTest {
    @Test void onlyThisViewsClearedAndAppliedPassCanContributeDepth() {
        var frame = new DhTerrainCoverage.Frame<Object>();
        var world = new Object();
        var other = new Object();
        frame.begin(world);
        frame.apply(world);
        assertFalse(frame.ready(world));
        frame.clear(world);
        frame.apply(other);
        assertFalse(frame.ready(world));
        frame.apply(world);
        assertTrue(frame.ready(world));
        assertFalse(frame.ready(other));
        frame.clear(world);
        assertFalse(frame.ready(world));
        frame.apply(world);
        frame.begin(world);
        assertFalse(frame.ready(world));
        frame.clear(world);
        frame.begin(null);
        frame.apply(world);
        assertFalse(frame.ready(world));
    }

    @Test void leavesLocalOpeningsToNearTerrainAndSmoothlyReachesTheCubicLimit() {
        assertEquals(0f, DhTerrainCoverage.altitudeWeight(9, 128));
        assertEquals(.5f, DhTerrainCoverage.altitudeWeight(96, 128));
        assertEquals(1f, DhTerrainCoverage.altitudeWeight(128, 128));
        assertEquals(1f, DhTerrainCoverage.altitudeWeight(5300, -1));
        assertEquals(0f, DhTerrainCoverage.altitudeWeight(Double.NaN, 128));
    }
}
