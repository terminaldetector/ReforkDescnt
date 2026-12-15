package com.terminaldetector.drmd.entity.mob;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class TripodSalvageTest {
    @Test void failedSpawnCanRetryAndNestedCallbacksCannotPayTwice(){
        var parts=new TripodSalvage();
        assertFalse(parts.release(-1,()->false));
        assertEquals(0,parts.mask());
        assertTrue(parts.release(-1,()->parts.release(-1,()->fail("duplicate in callback"))));
        assertEquals(1,parts.mask());
        assertTrue(parts.release(1,()->true));
        assertEquals(3,parts.mask());
    }

    @Test void savesPreserveClaimEvenAfterWearWasRepaired(){
        var parts=new TripodSalvage();
        parts.restore(0,255);
        assertTrue(parts.release(-1,()->fail("old broken side cannot pay")));
        var repaired=new TripodSalvage();
        repaired.restore(parts.mask(),0);
        assertTrue(repaired.release(-1,()->fail("repair cannot regenerate a trophy")));
        assertTrue(repaired.release(1,()->true));
        assertEquals(3,repaired.mask());
    }
}
