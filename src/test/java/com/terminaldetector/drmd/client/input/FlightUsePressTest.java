package com.terminaldetector.drmd.client.input;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FlightUsePressTest {
    @Test void leavingAControlOrUsingTheLastItemNeverFiresOnTheSamePress() {
        for(var initial : new FlightUsePress.Route[]{FlightUsePress.Route.VANILLA,FlightUsePress.Route.CONTROL}) {
            var press=new FlightUsePress();
            assertFalse(press.claimed());
            press.route(initial);
            assertTrue(press.claimed());
            press.route(FlightUsePress.Route.MODULE);
            assertFalse(press.module());
            assertEquals(initial==FlightUsePress.Route.CONTROL,press.consumed());
            press.release();
            press.route(FlightUsePress.Route.MODULE);
            assertTrue(press.module());
            assertTrue(press.consumed());
            press.release();
            assertFalse(press.module());
        }
    }
}
