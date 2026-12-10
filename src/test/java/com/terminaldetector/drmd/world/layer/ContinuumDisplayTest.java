package com.terminaldetector.drmd.world.layer;

import com.terminaldetector.drmd.world.atmosphere.AtmosphereColumn;
import com.terminaldetector.drmd.world.level.ContinuumAltitudeProfile;
import net.minecraft.util.math.Vec3d;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ContinuumDisplayTest {
    private static final int TOP = ContinuumAltitudeProfile.CUBIC_MOON_WORLD_TOP_Y;
    private static final int BOTTOM = -16_384;
    private static final ContinuumAltitudeProfile.MoonBounds MOON = ContinuumAltitudeProfile.moonBounds(true);

    @Test
    void orbitAndTransitUseEarthDatumAcrossColumns() {
        int datum = ContinuumAltitudeProfile.EARTH_REFERENCE_Y;
        int orbit = datum + ContinuumAltitudeProfile.END_START;
        int transit = datum + ContinuumAltitudeProfile.MOON_FAR_START;
        assertEquals("Upper atmosphere", at(0, orbit - 0.1).label());
        assertEquals("End orbit", at(0, orbit).label());
        assertEquals("End orbit", at(MOON.minX(), transit - 0.1).label());
        assertEquals(at(0, transit), at(MOON.minX(), transit));
        assertEquals("Earth-Moon transit", at(0, transit).label());
        assertFalse(at(0, transit).hasTerrainBiome());
        var air = AtmosphereColumn.sampleContinuum(transit, TOP);
        assertEquals(ContinuumAltitudeProfile.MOON_FAR_START, air.relativeHeight());
        assertEquals(1f, air.vacuum());
    }

    @Test
    void moonIsVisibleInTheHudOnlyWithinItsThreeDimensionalBounds() {
        assertEquals("Earth-Moon transit", at(MOON.minX() - 0.1, MOON.minY()).label());
        assertEquals("Earth-Moon transit", at(MOON.minX(), MOON.minY() - 0.1).label());
        assertEquals("Moon", at(MOON.minX(), MOON.minY()).label());
        assertEquals("Moon", at(MOON.maxX() - 0.1, MOON.maxY() - 0.1).label());
        assertTrue(at(MOON.minX(), MOON.minY()).hasTerrainBiome());
        assertEquals("Earth-Moon transit", at(MOON.maxX(), MOON.minY()).label());
        assertEquals("Earth-Moon transit", at(MOON.minX(), MOON.maxY()).label());
        assertFalse(at(MOON.minX(), TOP).insideWorld());
    }

    private static WorldLayer.Display at(double x, double y) {
        return WorldLayer.displayContinuum(BOTTOM, TOP, MOON, new Vec3d(x, y, 0));
    }
}
