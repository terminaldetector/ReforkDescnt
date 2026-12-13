package com.terminaldetector.drmd.client.flight;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FlightReconciliationTest {
    @Test void blockedClientDoesNotLoseItsColumnEvenAfterQueuedCommandsDrain() {
        // A streamed boundary holds the client for 100 ticks. Include all 16 possible
        // outstanding commands at the measured sustained speed of 2.86 blocks per tick.
        double server = 0, client = 0;
        int queued = 16, withheld = 0;
        for (int tick = 0; tick < 200; tick++) {
            if (queued > 0) { server += 2.86; queued--; }
            double gap = server - client;
            double fix = tick < 100 ? 0 : Math.min(gap,FlightReconciliation.stepLimit(gap,true));
            client += fix;
            gap -= fix;
            if (FlightReconciliation.waitForClient(gap*gap, fix*fix, tick < 100)) withheld++;
            else { queued++; if (tick >= 100) client += 2.86; }
            assertTrue(server-client < 4*16);
        }
        assertTrue(withheld >= 98);
        assertEquals(server + 2.86, client, .001);
        assertEquals(1,queued);
    }

    @Test void preserveSteeringWhenTheCorrectionIsAgainstActualTerrain() {
        assertFalse(FlightReconciliation.waitForClient(900,0,false));
        assertTrue(FlightReconciliation.waitForClient(900,0,true));
        assertFalse(FlightReconciliation.waitForClient(36,0,true));
        assertEquals(.2,FlightReconciliation.stepLimit(100,false));
        assertEquals(.2,FlightReconciliation.stepLimit(.5,true));
        assertEquals(2.5,FlightReconciliation.stepLimit(100,true));
    }
}
