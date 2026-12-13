package com.terminaldetector.drmd.hyrender.core;

import com.terminaldetector.drmd.hyrender.physics.MaskIslands;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RubblePileTest {
    @Test void additionsNeverEraseMaterialOrIntroduceFloatingCells() {
        long mask = 0;
        for (int count = 1; count <= RubblePile.CAPACITY; count++) {
            long next = RubblePile.combine(mask, Long.MIN_VALUE);
            assertTrue(RubblePile.isPile(next));
            assertTrue(MaskIslands.isConnected(next));
            assertEquals(count, Long.bitCount(next));
            assertEquals(mask, next & mask);
            assertEquals(0L, (next >>> 16) & ~next);
            mask = next;
        }
        assertEquals(0L, RubblePile.combine(mask, 1L));
    }

    @Test void checkedAggregationPreservesVolumeRegardlessOfIncomingPose() {
        long first = RubblePile.combine(0, 0xffff000000000000L);
        long full = RubblePile.combine(first, 0xffffffffL);
        assertEquals(48, Long.bitCount(full));
        assertEquals(full, RubblePile.combine(RubblePile.combine(0, 0xffffffffL), 0xffffL));
        assertEquals(0L, RubblePile.combine(first, 0));
        assertEquals(0L, RubblePile.combine(0, 0x1ffffffffL));
        assertEquals(0L, RubblePile.combine(first & ~(1L<<5), 0xff));
    }
}
