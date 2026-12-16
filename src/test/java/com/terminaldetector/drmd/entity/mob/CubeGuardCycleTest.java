package com.terminaldetector.drmd.entity.mob;

import org.junit.jupiter.api.Test;

import static com.terminaldetector.drmd.entity.mob.CubeGuardCycle.*;
import static org.junit.jupiter.api.Assertions.*;

class CubeGuardCycleTest {
    @Test void allSixSidesCanOpenWithDeterministicCornerTies() {
        assertEquals(Face.EAST, facing(5,5,5));
        assertEquals(Face.WEST, facing(-4,1,3));
        assertEquals(Face.UP, facing(1,4,-3));
        assertEquals(Face.DOWN, facing(0,-2,2));
        assertEquals(Face.NORTH, facing(-1,2,-5));
        assertEquals(Face.SOUTH, facing(-1,2,5));
        assertEquals(Face.OFF, facing(0,0,0));
    }

    @Test void changingTargetOrFaceRestartsWarningAndRecoveryClosesAllSides() {
        var cycle = new CubeGuardCycle();
        assertFalse(cycle.update(0, 10, Face.EAST));
        assertFalse(cycle.update(WARNING, 10, Face.DOWN));
        assertFalse(cycle.update(2 * WARNING, 11, Face.DOWN));
        assertFalse(cycle.update(3 * WARNING - 1, 11, Face.DOWN));
        assertEquals(Face.DOWN, cycle.active());
        assertTrue(cycle.update(3 * WARNING, 11, Face.DOWN));
        assertEquals(Face.OFF, cycle.active());
        assertFalse(cycle.update(3 * WARNING + REST - 1, 10, Face.WEST));
        assertEquals(Face.OFF, cycle.active());
        assertFalse(cycle.update(3 * WARNING + REST, 10, Face.WEST));
        assertEquals(Face.WEST, cycle.active());
    }

    @Test void losingSightCancelsCharge() {
        var cycle = new CubeGuardCycle();
        assertFalse(cycle.update(0, 1, Face.SOUTH));
        assertFalse(cycle.update(WARNING, 0, Face.OFF));
        assertEquals(Face.OFF, cycle.active());
        assertFalse(cycle.update(WARNING + 1, 1, Face.SOUTH));
        assertFalse(cycle.update(2 * WARNING, 1, Face.SOUTH));
        assertTrue(cycle.update(2 * WARNING + 1, 1, Face.SOUTH));
    }
}
