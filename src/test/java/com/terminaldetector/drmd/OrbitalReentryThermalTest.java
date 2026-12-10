package com.terminaldetector.drmd;

import com.terminaldetector.drmd.world.atmosphere.OrbitalReentryThermal;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OrbitalReentryThermalTest {
    @Test
    void acceptedDenseAirMotionWarmsThenWearsAndVacuumCools() {
        int top = 523_296;
        double movingInAir = OrbitalReentryThermal.exposure(120, top, 115);
        assertTrue(movingInAir > OrbitalReentryThermal.exposure(800, top, 115));
        assertEquals(0, OrbitalReentryThermal.exposure(2_500, top, 115));
        assertEquals(0, OrbitalReentryThermal.exposure(120, top, 0));

        var thermal = OrbitalReentryThermal.advance(OrbitalReentryThermal.COLD, movingInAir, .05);
        assertTrue(thermal.heat() > 0);
        assertEquals(0, thermal.wear());
        for (int tick = 0; tick < 30; tick++) {
            thermal = OrbitalReentryThermal.advance(thermal, movingInAir, .05);
        }
        assertTrue(thermal.heat() > .5 && thermal.wear() > 0 && thermal.wear() <= 4);
        assertEquals(thermal, OrbitalReentryThermal.advance(thermal, movingInAir, 0));

        var remainder = thermal.spend(OrbitalReentryThermal.MAX_WEAR_PER_FRAME);
        assertEquals(thermal.heat(), remainder.heat());
        assertTrue(remainder.wear() < thermal.wear());
        var cooled = OrbitalReentryThermal.advance(remainder, 0, .05);
        assertTrue(cooled.heat() < remainder.heat() && cooled.wear() < remainder.wear());
    }
}
