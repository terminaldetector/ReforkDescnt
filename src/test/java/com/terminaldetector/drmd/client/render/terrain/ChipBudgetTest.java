package com.terminaldetector.drmd.client.render.terrain;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ChipBudgetTest {
    @Test void floodsShareOneBirthBudgetAndRespectActiveCeiling() {
        var budget = new ChipBudget();
        int live = 0;
        for (int i = 0; i < 2000; ++i) live += budget.claim(-2L, 1, 16, 48, live);
        assertEquals(16, live);
        budget.beginTick();
        assertEquals(1, budget.claim(-2L, 1, 16, 48, 47));
        assertEquals(0, budget.claim(-2L, 1, 16, 48, 48));
        assertEquals(0, budget.claim(-2L, 1, 16, 999, 128));
    }

    @Test void rejectedAndFarCutsDoNotStarveCloseCuts() {
        var budget = new ChipBudget();
        for (int i = 0; i < 200; ++i) {
            assertEquals(0, budget.claim(3, 1, 16, 0, 0));
            assertEquals(0, budget.claim(3, 256, 16, 48, 0));
            assertEquals(0, budget.claim(3, Double.NaN, 16, 48, 0));
            assertEquals(0, budget.claim(0, 0, 16, 48, 0));
        }
        assertEquals(3, budget.claim(-2L, 225, 16, 48, 0));
        assertEquals(6, budget.claim(-2L, 1, 16, 48, 0));
    }

    @Test void spawnPointsFollowOnlyRemovedCellsIncludingTheUpperBit() {
        for (long mask : new long[]{1L, Long.MIN_VALUE, 0x8000_0000_0000_0001L, -2L, 0x5500_2200_0900_5500L}) {
            int n = new ChipBudget().claim(mask, 0, 16, 48, 0);
            long used = 0;
            for (int i = 0; i < n; ++i) {
                int bit = ChipBudget.sample(mask, i, n);
                assertTrue(bit >= 0 && bit < 64);
                assertNotEquals(0L, mask & (1L << bit));
                used |= 1L << bit;
            }
            assertEquals(Math.min(n, Long.bitCount(mask)), Long.bitCount(used));
        }
    }
}
