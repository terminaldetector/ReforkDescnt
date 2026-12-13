package com.terminaldetector.drmd.world.store;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class EarthReliefTest {
    @Test void sampleGroundWithoutOrbitAndPreserveAllGridExtremes() {
        var map = EarthRelief.sample((x,y,z) -> {
            assertTrue(y >= 0 && y < 320);
            return (x == 0 && z == 0 ? 0 : x < 0 ? 86 : z > 0 ? 319 : 67) - y + .5;
        });
        var copy = EarthRelief.decode(map.encode());
        assertEquals(1, copy.height(0,0));
        assertEquals(87, copy.height(-8192,-8192));
        assertEquals(320, copy.height(8192,8192));
        assertEquals(68, copy.height(8192,-8192));
        assertEquals(44, copy.height(-4,0));
        assertEquals(SurfaceSection.NO_HEIGHT, copy.height(-8193,0));
        assertEquals(SurfaceSection.NO_HEIGHT, copy.height(0,Integer.MAX_VALUE));
        assertArrayEquals(map.encode(), copy.encode());
    }

    @Test void handlesNegativeCoordinatesAndDoesNotMirrorTerrain() {
        var relief = EarthRelief.sample((x,y,z) -> 92.1 + x / 128. - y);
        int last = -1;
        for (int x = -8192; x <= 8192; x++) {
            short h = relief.height(x, -31);
            assertTrue(h >= last);
            assertEquals(93 + x / 128., h, 1.5);
            last = h;
        }
    }

    @Test void scaledOceansFollowTheSphereAndPreserveTheWaterDepthOnTheWire() {
        for (var scale : com.terminaldetector.drmd.world.level.PlanetScale.values()) {
            var coast = EarthRelief.coast(scale, 3123);
            byte[] data = coast.encode();
            assertEquals(EarthRelief.BYTES, data.length);
            var copy = EarthRelief.decode(data);
            assertTrue(copy.spherical());
            assertArrayEquals(data, copy.encode());
            assertTrue(copy.elevation(8,-128) < -10);
            assertEquals(63, copy.height(8,-128));
            assertTrue(copy.height(8192,-8192) < 0);
            assertEquals(SurfaceSection.NO_HEIGHT, copy.height(8193, 0));
            data[2] = 0;
            assertThrows(IllegalArgumentException.class, () -> EarthRelief.decode(data));
        }
    }

    @Test void rejectInvalidHeightsAndLengths() {
        assertThrows(IllegalArgumentException.class, () -> EarthRelief.decode(new byte[EarthRelief.BYTES-1]));
        byte[] invalid = new byte[EarthRelief.BYTES];
        invalid[0] = 2;
        assertThrows(IllegalArgumentException.class, () -> EarthRelief.decode(invalid));
    }
}
