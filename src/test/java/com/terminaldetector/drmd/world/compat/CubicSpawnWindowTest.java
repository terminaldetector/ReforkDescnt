package com.terminaldetector.drmd.world.compat;

import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import static org.junit.jupiter.api.Assertions.*;

class CubicSpawnWindowTest {
    @Test void absentColumnNeverScansHalfAMillionBlocks() {
        var probes = new ArrayList<Integer>();
        int floor = CubicSpawnWindow.floor(-512000, 161, y -> {probes.add(y); return false;});
        assertTrue(floor > 162);
        assertEquals(java.util.List.of(10), probes);
    }

    @Test void stopBeforeUnloadedSectionEvenWhenThereIsGroundBelow() {
        var probes = new ArrayList<Integer>();
        int floor = CubicSpawnWindow.floor(-512000, 160, y -> {probes.add(y); return y != 8;});
        assertEquals(144, floor);
        assertEquals(java.util.List.of(10, 9, 8), probes);
    }

    @Test void fullSpanKeepsWorldBottomAndSignedIndices() {
        assertEquals(-34, CubicSpawnWindow.floor(-34, -1, y -> y >= -3));
        assertEquals(-16, CubicSpawnWindow.floor(-512000, -1, y -> y == -1));
        assertEquals(523264, CubicSpawnWindow.floor(-512000, 523295, y -> y >= 32704));
        assertEquals(-512000, CubicSpawnWindow.floor(-512000, -512001, y -> fail()));
    }
}
