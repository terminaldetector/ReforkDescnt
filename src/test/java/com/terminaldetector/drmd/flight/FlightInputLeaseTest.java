package com.terminaldetector.drmd.flight;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FlightInputLeaseTest {
    @Test void staleStickAndOneShotButtonsCannotLeakIntoAReconnectedSession() {
        var a = new FlightSystem.InputState();
        var b = new FlightSystem.InputState();
        a.receive(7, 1, -1, .25f, 0, true, true);
        b.receive(15, .5f, 0, 0, 0, true, false);
        a.hook = true;
        a.expire(26);
        assertTrue(a.afterburner);
        a.expire(27);
        b.expire(27);
        assertEquals(0, a.forward);
        assertEquals(0, a.strafe);
        assertEquals(0, a.vertical);
        assertFalse(a.dash || a.hook || a.afterburner);
        assertTrue(b.afterburner);
        assertEquals(.5f, b.forward);
    }

    @Test void invalidAxesNeutralizeIndividuallyAndNewInputResumesImmediately() {
        var controls = new FlightSystem.InputState();
        controls.receive(Integer.MAX_VALUE - 3, Float.NaN, Float.POSITIVE_INFINITY, 8, -7, true, false);
        controls.expire(Integer.MIN_VALUE);
        assertEquals(0, controls.forward);
        assertEquals(0, controls.strafe);
        assertEquals(1, controls.vertical);
        assertEquals(-1, controls.roll);
        controls.expire(Integer.MIN_VALUE + 16);
        assertFalse(controls.afterburner);
        controls.receive(500, .4f, 0, 0, 0, true, true);
        controls.receive(501, .2f, 0, 0, 0, true, false);
        assertTrue(controls.dash);
        assertEquals(.2f, controls.forward);
    }
}
