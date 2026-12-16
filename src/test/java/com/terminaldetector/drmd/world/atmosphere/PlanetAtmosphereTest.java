package com.terminaldetector.drmd.world.atmosphere;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PlanetAtmosphereTest {
    @Test void fluidsAndSmokeUseTheSamePressureAsFlight() {
        assertEquals(AtmosphereBand.DEEP_PRESSURE, band(-120));
        assertEquals(AtmosphereBand.CLASSIC, band(0));
        assertEquals(AtmosphereBand.CLASSIC, band(270));
        assertEquals(AtmosphereBand.THIN, band(300));
        assertEquals(AtmosphereBand.THIN, band(1000));
        assertEquals(AtmosphereBand.NEAR_SPACE, band(1152));
        assertFalse(AtmosphereRules.isWeightlessFluid(null, 0, 10_000, 0));
    }

    private static AtmosphereBand band(double relativeHeight) {
        return AtmosphereBand.fromColumn(AtmosphereColumn.sample(relativeHeight, 0, 523296));
    }
}
