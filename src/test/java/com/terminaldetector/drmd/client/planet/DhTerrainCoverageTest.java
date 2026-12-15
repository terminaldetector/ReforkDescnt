package com.terminaldetector.drmd.client.planet;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class DhTerrainCoverageTest {
    @Test
    void completeSurfaceArrivesOverHalfASecond() {
        assertEquals(0f, DhTerrainCoverage.arrivalWeight(-1));
        assertEquals(.5f, DhTerrainCoverage.arrivalWeight(250_000_000L));
        assertEquals(1f, DhTerrainCoverage.arrivalWeight(500_000_000L));
        assertEquals(1f, DhTerrainCoverage.arrivalWeight(Long.MAX_VALUE));
    }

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

    @Test void earlyReturnDiffersFromCancelledOrSplitPasses() {
        var frame = new DhTerrainCoverage.Frame<Object>();
        var world = new Object();
        frame.begin(world);
        assertFalse(frame.skipped(world));
        frame.finish(new Object());
        assertFalse(frame.skipped(world));
        frame.finish(world);
        assertTrue(frame.skipped(world));

        frame.begin(world);
        frame.enter(world);
        frame.clear(world);
        frame.enter(world);
        frame.apply(world);
        frame.finish(world);
        assertTrue(frame.attempted(world));
        assertFalse(frame.skipped(world));
        assertFalse(frame.ready(world));
        frame.clear(world);
        frame.apply(world);
        assertTrue(frame.ready(world));
        frame.enter(world);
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
