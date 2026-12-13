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

    @Test void relocatingLargePilesRequiresIntactProvenanceAndDoesNotRaiseTheShardLimit() {
        long mask = 0;
        for (int count=1; count<=RubblePile.CAPACITY; count++) {
            mask = RubblePile.combine(mask, 1);
            if (count <= RubblePile.MAX_FRAGMENT) continue;
            assertTrue(RubblePile.canRelocate(mask, 0, true));
            assertFalse(RubblePile.canRelocate(mask, 0, false));
            assertFalse(RubblePile.canRelocate(mask, 1, true));
            assertFalse(RubblePile.canRelocate(mask ^ 1L ^ Long.MIN_VALUE, 0, true));
            assertEquals(0, RubblePile.combine(0, mask));
        }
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
