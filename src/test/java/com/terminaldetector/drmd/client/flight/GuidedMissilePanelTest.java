package com.terminaldetector.drmd.client.flight;

import com.terminaldetector.drmd.client.flight.GuidedMissileClient.Panel;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class GuidedMissilePanelTest {
    @Test
    void cameraYieldsSpaceToTheReticleAndShrinksBeforeDroppingVideo() {
        assertNull(Panel.fit(64, 200));
        assertNull(Panel.fit(120, 46));
        var small = Panel.fit(120, 58);
        assertFalse(small.footer());
        assertTrue(small.total() <= 58);
        var full = Panel.fit(120, 140);
        assertTrue(full.footer());
        assertTrue(full.width() <= 116);
        assertEquals(16.0 / 9, full.width() / (double) full.height(), .02);
    }
}
