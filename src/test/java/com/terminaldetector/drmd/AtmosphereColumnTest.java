package com.terminaldetector.drmd;

import com.terminaldetector.drmd.world.atmosphere.AtmosphereColumn;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AtmosphereColumnTest {
    @Test
    void atmosphereAndCloudsFadeContinuouslyIntoVacuum() {
        var previous = AtmosphereColumn.sample(63, 63, 16_384);
        assertEquals(1f, previous.density());
        assertEquals(1f, previous.cloudVisibility());
        for (int y = 64; y <= 1500; y++) {
            var sample = AtmosphereColumn.sample(y, 63, 16_384);
            assertTrue(sample.density() <= previous.density());
            assertTrue(sample.cloudVisibility() <= previous.cloudVisibility());
            assertTrue(previous.density() - sample.density() < 0.01f);
            assertTrue(previous.cloudVisibility() - sample.cloudVisibility() < 0.01f);
            assertTrue(sample.airDrag() > 0);
            previous = sample;
        }
        assertEquals(0f, previous.density());
        assertEquals(0f, previous.cloudVisibility());
        assertEquals(AtmosphereColumn.sample(4999, 63, 16_384).airDrag(),
                AtmosphereColumn.sample(5001, 63, 16_384).airDrag());
    }

    @Test
    void cloudAndFogTransitionsFollowTheSurfaceAndFitInsideTheWorld() {
        assertEquals(AtmosphereColumn.sample(555, 63, 16_384),
                AtmosphereColumn.sample(625, 133, 16_384));
        assertEquals(0f, AtmosphereColumn.sample(319, 63, 320).density());
        assertEquals(1f, AtmosphereColumn.sample(110, 110, 320).density());
    }
}
