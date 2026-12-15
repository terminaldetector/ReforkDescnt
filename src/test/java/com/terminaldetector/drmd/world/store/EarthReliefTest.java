package com.terminaldetector.drmd.world.store;

import com.terminaldetector.drmd.client.planet.PlanetClientState;
import com.terminaldetector.drmd.world.level.PlanetScale;
import java.util.List;
import java.util.OptionalLong;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class EarthReliefTest {
    @Test void sampleGroundWithoutOrbitAndPreserveAllGridExtremes() {
        var map = EarthRelief.sample((x,y,z) -> {
            assertTrue(y >= 0 && y < 320);
            return (x == 0 && z == 0 ? 0 : x < 0 ? 86 : z > 0 ? 319 : 67) - y + .5;
        });
        var copy = EarthRelief.decode(map.encode());
        assertTrue(copy.coastSalt(PlanetScale.LIGHT).isEmpty());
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
        for (var scale : PlanetScale.values()) {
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

    @Test void coastMetadataPreservesEveryTagAndElevationIncludingOldPackets() {
        for (var scale : PlanetScale.values()) {
            for (long salt : new long[]{0, -1, Long.MIN_VALUE, Long.MAX_VALUE, 0xbfdce734129563a4L}) {
                var source = EarthRelief.coast(scale, salt);
                byte[] wire = source.encode();
                assertEquals(8450, wire.length);
                var copy = EarthRelief.decode(wire);
                assertEquals(OptionalLong.of(salt), source.coastSalt(scale));
                assertEquals(OptionalLong.of(salt), copy.coastSalt(scale));
                int nearIce = copy.polarTint(0,2048,copy.elevation(0,2048),0x123e68);
                assertNotEquals(0x123e68,nearIce);
                assertEquals(source.polarTint(0,2048,source.elevation(0,2048),0x123e68),nearIce);
                assertEquals(0x123e68,copy.polarTint(8,-128,copy.elevation(8,-128),0x123e68));
                for (var other : PlanetScale.values())
                    if (other != scale) assertTrue(copy.coastSalt(other).isEmpty());
                assertArrayEquals(wire, copy.encode());

                byte[] legacy = wire.clone();
                for (int i = 0; i < legacy.length; i += 2) {
                    assertEquals(0x80 | scale.earthDiameter() / 64000, legacy[i] & 255);
                    legacy[i+1] &= 127;
                    int x = (i / 2) % 65 - 32, z = (i / 2) / 65 - 32;
                    assertEquals(source.elevation(8*x*Math.abs(x), 8*z*Math.abs(z)), legacy[i+1]-64);
                }
                var old = EarthRelief.decode(legacy);
                assertTrue(old.spherical());
                assertTrue(old.coastSalt(scale).isEmpty());
                assertEquals(0x123e68,old.polarTint(0,2048,old.elevation(0,2048),0x123e68));
                assertArrayEquals(legacy, old.encode());
            }
        }
    }

    @Test void damagedOrOutOfRangeMetadataDoesNotInventASalt() {
        var packet = EarthRelief.coast(PlanetScale.MEDIUM, 0).encode();
        for (int word : new int[]{0, 7, 8, 71, 72, 103, 104, 4224}) {
            var broken = packet.clone();
            broken[word * 2 + 1] ^= (byte)0x80;
            assertThrows(IllegalArgumentException.class, () -> EarthRelief.decode(broken));
        }
    }

    @Test void clientDropsSaltOnWorldChangeAndIgnoresMismatchedProfiles() {
        var state = PlanetClientState.INSTANCE;
        var scale = PlanetScale.EXTREME;
        state.clear();
        try {
            assertTrue(state.coastSalt(scale).isEmpty());
            state.acceptRelief(EarthRelief.decode(EarthRelief.coast(scale, -327).encode()));
            state.apply(42, List.of(), List.of());
            assertEquals(OptionalLong.of(-327), state.coastSalt(scale));
            assertTrue(state.coastSalt(PlanetScale.LIGHT).isEmpty());
            state.apply(43, List.of(), List.of());
            assertTrue(state.coastSalt(scale).isEmpty());
        } finally {
            state.clear();
        }
    }

    @Test void rejectInvalidHeightsAndLengths() {
        assertThrows(IllegalArgumentException.class, () -> EarthRelief.decode(new byte[EarthRelief.BYTES-1]));
        byte[] invalid = new byte[EarthRelief.BYTES];
        invalid[0] = 2;
        assertThrows(IllegalArgumentException.class, () -> EarthRelief.decode(invalid));
    }
}
