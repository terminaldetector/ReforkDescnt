package com.terminaldetector.drmd.world.layer;

import com.terminaldetector.drmd.world.atmosphere.AtmosphereColumn;
import com.terminaldetector.drmd.world.level.ContinuumAltitudeProfile;
import com.terminaldetector.drmd.world.level.PlanetScale;
import com.terminaldetector.drmd.world.level.ArchonMoon;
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
        assertEquals("Earth-Moon transit", at(MOON.minX(), MOON.minY()).label());
        assertEquals("Earth-Moon transit", at(MOON.maxX() - 0.1, MOON.maxY() - 0.1).label());
        assertEquals("L1 · Crust", at(ArchonMoon.CENTER_X, MOON.minY() + 1).label());
        assertEquals("L6 · Shield", at(ArchonMoon.CENTER_X, ArchonMoon.CENTER_Y - 6000).label());
        assertEquals("L7 · Reactor", at(ArchonMoon.CENTER_X, ArchonMoon.CENTER_Y).label());
        assertTrue(at(ArchonMoon.CENTER_X, MOON.minY() + 1).hasTerrainBiome());
        var legacy = ContinuumAltitudeProfile.moonBounds(false);
        assertEquals("Moon", WorldLayer.displayContinuum(BOTTOM, TOP, legacy,
                new Vec3d(legacy.minX(), legacy.minY(), legacy.minZ())).label());
        assertEquals("Earth-Moon transit", at(MOON.maxX(), MOON.minY()).label());
        assertEquals("Earth-Moon transit", at(MOON.minX(), MOON.maxY()).label());
        assertFalse(at(MOON.minX(), TOP).insideWorld());
    }

    private static WorldLayer.Display at(double x, double y) {
        return WorldLayer.displayContinuum(BOTTOM, TOP, MOON, new Vec3d(x, y, 0));
    }

    @Test
    void scaledBodiesShowCrustAtCornersAndReactorAtTheActualCentre() {
        for (var scale : PlanetScale.values()) {
            var moon = scale.moonBounds();
            var corner = new Vec3d(moon.maxX() - 1, moon.maxY() - 1, moon.minZ() + 1);
            var centre = new Vec3d(ArchonMoon.CENTER_X, scale.moonCenterY(), ArchonMoon.CENTER_Z);
            assertEquals("L1 · Crust", WorldLayer.displayContinuum(BOTTOM, TOP, moon, corner, scale).label());
            assertEquals("L7 · Reactor", WorldLayer.displayContinuum(BOTTOM, TOP, moon, centre, scale).label());
            assertEquals("Earth-Moon transit",
                    WorldLayer.displayContinuum(BOTTOM, TOP, moon, corner.add(1, 0, 0), scale).label());
        }
    }
}
