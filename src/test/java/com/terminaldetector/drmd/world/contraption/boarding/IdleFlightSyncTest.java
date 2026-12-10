package com.terminaldetector.drmd.world.contraption.boarding;

import com.terminaldetector.drmd.network.FlightBodyNetworking;
import net.minecraft.util.Identifier;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class IdleFlightSyncTest {
    private static final Identifier DIMENSION = Identifier.ofVanilla("overworld");

    @Test
    void onlyUnchangedIdleStatesWaitForTheHeartbeat() {
        var sync = new FlightBodySystem.IdleFlightSync();
        var resting = state(4, 8, 0, true, List.of());
        assertTrue(sync.needsUpdate(resting, true, 10));
        sync.sent(resting, 10);
        for (long tick = 11; tick < 30; tick++) assertFalse(sync.needsUpdate(resting, true, tick));
        assertTrue(sync.needsUpdate(resting, true, 30));
        sync.sent(resting, 30);
        assertFalse(sync.needsUpdate(resting, true, 31));
        assertTrue(sync.needsUpdate(resting, true, 29));
        assertTrue(sync.needsUpdate(resting, false, 31));
        assertTrue(sync.needsUpdate(state(5, 8, 0, true, List.of()), true, 31));
        assertTrue(sync.needsUpdate(state(4, 8.001, 0, true, List.of()), true, 31));
        assertTrue(sync.needsUpdate(state(4, 8, -0.0, true, List.of()), true, 31));
    }

    @Test
    void contactReleaseAndNewLeaseInvalidateTheOldFreeState() {
        var sync = new FlightBodySystem.IdleFlightSync();
        var free = state(4, 8, 0, true, List.of());
        sync.sent(free, 10);
        var hull = state(4, 8, 0, true, List.of(new FlightBodyNetworking.Geometry(6, 9L)));
        assertTrue(sync.needsUpdate(hull, false, 11));
        sync.sent(hull, 11);
        assertTrue(sync.needsUpdate(free, true, 12));
        sync.sent(free, 12);
        var release = state(4, 8, 0, false, List.of());
        assertTrue(sync.needsUpdate(release, false, 13));
        sync.sent(release, 13);
        assertTrue(sync.needsUpdate(free, true, 14));
        assertTrue(new FlightBodySystem.IdleFlightSync().needsUpdate(free, true, 14));
    }

    private static FlightBodyNetworking.State state(int ack, double x, double vz, boolean active,
                                                     List<FlightBodyNetworking.Geometry> geometry) {
        return new FlightBodyNetworking.State(2, ack, active, x, 72, 0, 0, 0, vz, DIMENSION, geometry);
    }
}
