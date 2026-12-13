package com.terminaldetector.drmd.network;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class DroneLoadoutSyncTest {
    @Test void respawnDimensionAndMenuTransitionsNeedFreshLoadouts() {
        var player = new Object();
        var world = new Object();
        var session = new DroneLoadoutSync.Session(player, world, 5, false);
        assertTrue(session.current(player, world, 5, false));
        assertFalse(session.current(new Object(), world, 6, false));
        assertFalse(session.current(player, new Object(), 6, false));
        assertFalse(session.current(player, world, 6, true));
        assertFalse(new DroneLoadoutSync.Session(player, world, 6, true).current(player, world, 6, false));
    }

    @Test void unchangedUpdatesDoNotPostponeTheHeartbeat() {
        var player = new Object();
        var world = new Object();
        var session = new DroneLoadoutSync.Session(player, world, 42, false);
        for (long tick = 42; tick < 142; ++tick) assertTrue(session.current(player, world, tick, false));
        assertFalse(session.current(player, world, 142, false));
        assertFalse(session.current(player, world, 41, false));
    }
}
