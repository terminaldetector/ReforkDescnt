package com.terminaldetector.drmd.flight;

import com.terminaldetector.drmd.client.portal.PortalTransform.Quat;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class GliderFramesTest {
    private static final long LEVEL = GliderFrames.pack(Quat.IDENTITY);
    private static final long TURN = GliderFrames.pack(new Quat(0, 1, 0, 0));

    @Test void halfTurnHasOnlyOneWireRepresentation() {
        assertEquals(TURN, GliderFrames.pack(new Quat(0, -1, 0, -0.0)));
        assertEquals(LEVEL, GliderFrames.pack(new Quat(0, 0, 0, -1)));
        assertNotEquals(0, GliderFrames.pack(new Quat(0, 0, 0, 0)));
        assertEquals(32767L, LEVEL);
        assertEquals(32767L << 32, TURN);
    }

    @Test void stablePoseIsReusedAndIdlePlayersStillEaseIntoATurn() {
        var view = new GliderFrames();
        var level = view.sample(LEVEL, 10, .8f);
        for (int age = 11; age < 70; age++) assertSame(level, view.sample(LEVEL, age, .5f));
        assertSame(level, view.sample(TURN, 70, 0));
        assertEquals(Math.sqrt(.5), Math.abs(view.sample(TURN, 71, 0).y()), 1e-6);
        assertEquals(GliderFrames.unpack(TURN), view.sample(TURN, 72, 0));
    }

    @Test void losingOnePilotDoesNotResetAnotherOrBlendAcrossRespawns() {
        var a = new GliderFrames();
        var b = new GliderFrames();
        a.sample(LEVEL, 0, 0);
        b.sample(LEVEL, 0, 0);
        b.sample(TURN, 1, 0);
        assertSame(Quat.IDENTITY, a.sample(0, 1, 0));
        assertEquals(1, a.sample(TURN, 2, 0).y(), 1e-8);
        assertEquals(Math.sqrt(.5), Math.abs(b.sample(TURN, 2, 0).y()), 1e-6);
        assertEquals(1, a.sample(LEVEL, 40, 0).w(), 1e-8);
        assertEquals(1, a.sample(TURN, 0, 0).y(), 1e-8);
    }
}
