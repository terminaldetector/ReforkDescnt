package com.terminaldetector.drmd.world.level;

import org.junit.jupiter.api.Test;

import static com.terminaldetector.drmd.world.level.ArchonMoon.*;
import static org.junit.jupiter.api.Assertions.*;

class ArchonMoonTest {
    private static final int BASE = CENTER_Y - RADIUS;

    @Test
    void sevenLayersUseTheSphereAndTheFullCubeAndShieldAtDiagonalEdges() {
        int[] heights = {24, 1_000, 6_000, 13_000, 20_000, 28_000, 30_000};
        Layer[] layers = {Layer.CRUST, Layer.LOGISTICS, Layer.INDUSTRY, Layer.RESEARCH, Layer.COMMAND, Layer.SHIELD, Layer.REACTOR};
        for (int i = 0; i < heights.length; i++) assertEquals(layers[i], layerAt(CENTER_X, BASE + heights[i], CENTER_Z));
        assertEquals(Layer.REACTOR, layerAt(CENTER_X + 4999.5, CENTER_Y + 4999.5, CENTER_Z + 4999.5));
        assertEquals(Layer.SHIELD, layerAt(CENTER_X + 5000, CENTER_Y, CENTER_Z));
        assertEquals(Layer.SHIELD, layerAt(CENTER_X + 6200, CENTER_Y + 6600, CENTER_Z));
        assertEquals(Layer.COMMAND, layerAt(CENTER_X + 6201, CENTER_Y + 6600, CENTER_Z));
        assertEquals(Layer.SPACE, layerAt(CENTER_X + RADIUS - 1, BASE + 1, CENTER_Z));
        assertTrue(contains(CENTER_X + RADIUS - 1, CENTER_Y, CENTER_Z));
    }

    @Test
    void lowerServiceShaftKeepsAContinuousFlightEnvelopeAndOpensSideBays() {
        for (int y = BASE; y <= CENTER_Y; y += 4) {
            assertTrue(routeWall(CENTER_X + 8, y, CENTER_Z + 8) < -3, "Y=" + y);
        }
        assertTrue(routeWall(CENTER_X, BASE + 1_000, CENTER_Z + 64) < -6);
        assertTrue(routeWall(CENTER_X, BASE + 1_000, CENTER_Z + 90) > 4);
        assertTrue(routeWall(CENTER_X + 75, BASE + 30_000, CENTER_Z) < 0);
        assertTrue(routeWall(CENTER_X + 24, BASE + 8, CENTER_Z) >= 8);
    }

    @Test
    void reactorHasPillarsAndOpenVolumeOnBothSidesOfCentre() {
        assertTrue(coreDensity(CENTER_X + 256, CENTER_Y + 64, CENTER_Z + 256) > 0);
        assertTrue(coreDensity(CENTER_X + 64, CENTER_Y + 64, CENTER_Z + 64) < 0);
        for (int x = 64; x <= 104; x += 2) {
            assertTrue(opensIntoCoreGallery(CENTER_X + x, CENTER_Y + 26, CENTER_Z + 64));
            assertTrue(coreDensity(CENTER_X + x, CENTER_Y + 26, CENTER_Z + 64) < 0);
        }
        assertTrue(coreDensity(CENTER_X - 64, CENTER_Y - 64, CENTER_Z - 64) < 0);
    }
}
