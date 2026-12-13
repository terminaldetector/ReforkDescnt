package com.terminaldetector.drmd.client.render.terrain;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ChipBurstsTest {
    @Test void closestCutsSurviveReverseOrderFloodAndCutoffTiesAreStable() {
        var queue = new ChipBursts<>(Integer[]::new);
        for (int i = 10000; i >= 1; --i) queue.offer(i, 1, i);
        queue.offer(-1, 2, ChipBudget.MAX_BIRTHS);
        assertEquals(ChipBudget.MAX_BIRTHS, queue.size());
        for (int i = 0; i < queue.size(); ++i) assertEquals(i + 1, queue.owner(i));
        queue.clear();
        assertEquals(0, queue.size());
        queue.offer(2, 8, 1000);
        assertEquals(2, queue.owner(0));
        assertEquals(8, queue.lost(0, ~8L));
    }

    @Test void oneBurstPerOwnerWithNoDustFromRepairedOrRemovedBlocks() {
        var queue = new ChipBursts<>(String[]::new);
        String a = new String("same position"), b = new String("same position");
        queue.offer(a, 1, 1);
        queue.offer(a, Long.MIN_VALUE, 1);
        queue.offer(b, 4, 1);
        queue.offer("miss", 0, 1);
        queue.offer("invalid", 4, Double.NaN);
        assertEquals(2, queue.size());
        assertSame(a, queue.owner(0));
        assertSame(b, queue.owner(1));
        assertEquals(Long.MIN_VALUE | 1, queue.lost(0, ~(Long.MIN_VALUE | 1)));
        assertEquals(Long.MIN_VALUE, queue.lost(0, ~Long.MIN_VALUE));
        assertEquals(0, queue.lost(0, -1L));
        assertEquals(0, queue.lost(0, 0));
        assertEquals(4, queue.lost(1, ~4L));
    }

    @Test void onlyNearbySolidChipsUseTheBoundedCollisionPool() {
        int contacts = 0;
        for (int i = 0; i < ChipBudget.CAPACITY; i++) {
            if (ChipBudget.contact(64, 16, contacts, false)) ++contacts;
        }
        assertEquals(ChipBudget.MAX_CONTACTS, contacts);
        assertFalse(ChipBudget.contact(1, 16, 0, true));
        assertFalse(ChipBudget.contact(65, 16, 0, false));
    }
}
