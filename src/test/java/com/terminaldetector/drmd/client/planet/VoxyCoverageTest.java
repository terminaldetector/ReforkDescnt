package com.terminaldetector.drmd.client.planet;

import org.junit.jupiter.api.Test;

import static com.terminaldetector.drmd.world.access.CubicAvailability.Backend.*;
import static org.junit.jupiter.api.Assertions.*;

class VoxyCoverageTest {
    private final VoxyCoverage.Frame<Object> frame = new VoxyCoverage.Frame<>();
    private final Object world = new Object();

    @Test void absentSkippedOrDisabledPassDoesNotHideTheFallback() {
        frame.begin(world, false);
        assertFalse(frame.covers(world, STOCK, false));
        frame.rendered(world, false);
        assertTrue(frame.covers(world, STOCK, false));
        frame.begin(world, false); // A second frame during the same game tick, Voxy disabled.
        assertFalse(frame.covers(world, STOCK, false));
        frame.end(false);
        frame.rendered(world, false);
        assertFalse(frame.covers(world, STOCK, false));
    }

    @Test void foreignWorldAndNestedViewsCannotClaimOrClearTheMainView() {
        frame.begin(world, false);
        frame.rendered(new Object(), false);
        frame.rendered(world, true);
        assertFalse(frame.covers(world, STOCK, false));
        frame.rendered(world, false);
        frame.begin(new Object(), true);
        assertFalse(frame.covers(world, STOCK, true));
        frame.end(true);
        assertTrue(frame.covers(world, STOCK, false));
        assertFalse(frame.covers(new Object(), STOCK, false));
        assertFalse(frame.covers(world, NATIVE_CUBIC, false));
        assertFalse(frame.covers(world, UNSUPPORTED, false));
    }
}
