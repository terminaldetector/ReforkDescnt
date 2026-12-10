package com.terminaldetector.drmd.client.flight;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FlightVelocityLeaseTest {
    @Test
    void legacyVelocityRemainsAvailableUntilTheCommandLeaseIsReady() {
        var world = new Object();
        var lease = new FlightBodyClient.CommandLease();

        assertFalse(lease.ownsVelocity(world));
        lease.update(world, true);
        assertTrue(lease.ownsVelocity(world));
        lease.update(world, false);
        assertFalse(lease.ownsVelocity(world));
    }

    @Test
    void onlyTheCurrentWorldCanSuppressLegacyVelocity() {
        var origin = new Object();
        var destination = new Object();
        var lease = new FlightBodyClient.CommandLease();
        lease.update(origin, true);

        assertTrue(lease.ownsVelocity(origin));
        assertFalse(lease.ownsVelocity(destination));
        lease.update(null, false);
        assertFalse(lease.ownsVelocity(origin));
        lease.update(destination, true);
        assertTrue(lease.ownsVelocity(destination));
        assertFalse(lease.ownsVelocity(origin));
    }
}
