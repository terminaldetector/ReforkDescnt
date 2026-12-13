package com.terminaldetector.drmd.ai;

import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class HeavyAttackCadenceTest {
    private final HeavyAttackCadence cadence = new HeavyAttackCadence();
    private final UUID target = new UUID(1, 1);

    @Test void mixedSwarmGetsThreeStaggeredAttacksAndARecoveryWindow() {
        var shots = new ArrayList<Integer>();
        for (int tick = 0; tick <= 40; tick++) {
            int at = tick;
            for (int actor = 0; actor < 128; actor++) {
                cadence.attempt(target, tick, () -> shots.add(at));
            }
        }
        assertEquals(List.of(0, 6, 12, 28, 34, 40), shots);
        assertEquals(1, cadence.size());
    }

    @Test void independentTargetsAndQuietPeriodsStartWithImmediateAdmission() {
        assertTrue(cadence.attempt(target, 10, () -> true));
        assertTrue(cadence.attempt(new UUID(1, 2), 10, () -> true));
        assertFalse(cadence.attempt(target, 15, () -> fail("cannot spend actor energy here")));
        assertTrue(cadence.attempt(target, 16, () -> true));
        for (long now : new long[]{32, 38, 44}) assertTrue(cadence.attempt(target, now, () -> true));
    }

    @Test void refusedOrReentrantSpawnsNeverSpendSlots() {
        assertFalse(cadence.attempt(target, 100, () -> false));
        assertThrows(IllegalStateException.class, () -> cadence.attempt(target, 100, () -> {
            throw new IllegalStateException("spawn cancelled");
        }));
        assertEquals(0, cadence.size());
        assertTrue(cadence.attempt(target, 100, () -> {
            assertFalse(cadence.attempt(target, 100, () -> fail("recursive spawn")));
            return true;
        }));
        assertFalse(cadence.attempt(target, 106, () -> false));
        assertTrue(cadence.attempt(target, 106, () -> true));
        assertTrue(cadence.attempt(target, 112, () -> true));
    }

    @Test void pressureOnlyRecyclesExpiredEntriesAndClockRollbackClearsOldWindows() {
        for (int i = 0; i < HeavyAttackCadence.CAPACITY; i++)
            assertTrue(cadence.attempt(new UUID(2, i), 10, () -> true));
        assertTrue(cadence.attempt(new UUID(2, 0), 16, () -> true));
        assertFalse(cadence.attempt(target, 25, () -> fail("no active eviction")));
        assertTrue(cadence.attempt(target, 26, () -> true));
        assertEquals(HeavyAttackCadence.CAPACITY, cadence.size());
        assertTrue(cadence.attempt(new UUID(2, 0), 26, () -> true));
        assertFalse(cadence.attempt(new UUID(2, 0), 32, () -> fail("retained burst history")));
        assertTrue(cadence.attempt(target, 1, () -> true));
        assertEquals(1, cadence.size());
    }
}
