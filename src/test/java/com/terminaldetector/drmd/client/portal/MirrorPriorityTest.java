package com.terminaldetector.drmd.client.portal;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertTrue;
import com.terminaldetector.drmd.client.portal.MirrorScreenBounds.Box;

class MirrorPriorityTest {
    @Test void centerBeatsBothCloserSideWalls() {
        long center=new Box(270,160,160,160,true).priority(700,480);
        assertTrue(center>new Box(0,0,270,480,true).priority(700,480));
        assertTrue(center>new Box(430,0,270,480,true).priority(700,480));
        assertTrue(new Box(0,0,100,100,true).priority(700,480)>Box.INVALID.priority(700,480));
    }
}
