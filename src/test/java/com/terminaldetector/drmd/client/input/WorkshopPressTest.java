package com.terminaldetector.drmd.client.input;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class WorkshopPressTest {
    @Test void holdingAndKeyboardRepeatsNeverRearmTheSameUse() {
        var input = new WorkshopPress();
        assertFalse(input.take());
        input.setPressed(true);
        assertTrue(input.take());
        for (int repeat = 0; repeat < 100; repeat++) {
            input.setPressed(true);
            assertFalse(input.take());
        }
        input.setPressed(false);
        assertFalse(input.take());
        input.setPressed(true);
        assertTrue(input.take());
    }

    @Test void quickTapSurvivesReleaseBeforeInputProcessing() {
        var input = new WorkshopPress();
        input.setPressed(true);
        input.setPressed(false);
        assertTrue(input.take());
        assertFalse(input.take());
        input.setPressed(true);
        input.setPressed(false);
        assertTrue(input.take());
    }
}
