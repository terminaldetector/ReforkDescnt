package com.terminaldetector.drmd.world.store;

import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SurfaceIngestLunarGroundTest {
    @Test
    void onlySignedGroundCubesFeedTheContinuumEarthObservation() {
        assertFalse(SurfaceIngest.intersectsContinuumGround(-80, -64));
        assertTrue(SurfaceIngest.intersectsContinuumGround(-64, -48));
        assertTrue(SurfaceIngest.intersectsContinuumGround(304, 320));
        assertFalse(SurfaceIngest.intersectsContinuumGround(320, 336));
        assertFalse(SurfaceIngest.intersectsContinuumGround(2048, 2064));
        assertFalse(SurfaceIngest.intersectsContinuumGround(80_032, 80_048));
    }

    @Test
    void groundSearchStopsAtTheFirstFullSectionWithASurface() {
        var checked = new ArrayList<Integer>();
        var ground = new SurfaceIngest.GroundSample(true, new BlockPos(2048, 219, 0));
        var sample = SurfaceIngest.highestLunarGround(y -> {
            checked.add(y);
            return y == 13 ? ground : SurfaceIngest.GroundSample.EMPTY;
        });
        assertSame(ground, sample);
        assertEquals(List.of(15, 14, 13), checked);
    }

    @Test
    void missingGroundVolumeIsNotEquivalentToAnEmptyEarthBand() {
        var checked = new ArrayList<Integer>();
        var sample = SurfaceIngest.highestLunarGround(y -> {
            checked.add(y);
            return y == 14 ? SurfaceIngest.GroundSample.UNKNOWN : SurfaceIngest.GroundSample.EMPTY;
        });
        assertSame(SurfaceIngest.GroundSample.UNKNOWN, sample);
        assertEquals(List.of(15, 14), checked);

        checked.clear();
        assertSame(SurfaceIngest.GroundSample.EMPTY,
                SurfaceIngest.highestLunarGround(y -> {
                    checked.add(y);
                    return SurfaceIngest.GroundSample.EMPTY;
                }));
        assertEquals(20, checked.size());
        assertEquals(15, checked.getFirst());
        assertEquals(-4, checked.getLast());
    }
}
