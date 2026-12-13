package com.terminaldetector.drmd.world.store;

import com.terminaldetector.drmd.client.planet.PlanetClientState;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class EarthSurfaceWindowTest {
    @Test void remotePilotGetsTheWholeFootprintWhileRepeatedEditsCannotStarveOtherCorners() {
        var window = new EarthSurfaceWindow();
        var seen = new HashSet<Long>();
        for (int pass = 0; pass < 8; pass++) {
            assertEquals(2, window.send(2, key -> {
                assertTrue(EarthSurfaceWindow.contains(key));
                seen.add(key);
                return true;
            }));
        }
        assertEquals(16, seen.size());
        for (int z = -2; z < 2; z++) for (int x = -2; x < 2; x++)
            assertTrue(seen.contains(SectionKey.of(0, x, z)));
        assertFalse(EarthSurfaceWindow.contains(SectionKey.of(0, 2, 0)));
        assertFalse(EarthSurfaceWindow.contains(SectionKey.of(0, -3, 0)));
        assertFalse(EarthSurfaceWindow.contains(SectionKey.of(0, 0, 0, 0)));
        assertEquals(0, window.send(2, seen::add));
        seen.remove(SectionKey.of(0, 1, -1));
        assertEquals(1, window.send(2, seen::add));
    }

    @Test void onlyChangedEarthCellsAndWorldReplacementInvalidateTheEarthMesh() {
        var state = PlanetClientState.INSTANCE;
        state.clear();
        try {
            state.apply(42, List.of(), List.of());
            long before = state.earthRevision();
            var tile = new SurfaceSection();
            tile.set(31, 31, 180, 0x123456);
            state.acceptSection(SectionKey.of(0, 4, 0), tile.toBytes()); // X=2048 near Moon landing
            state.acceptSection(SectionKey.of(1, 0, 0), tile.toBytes());
            assertEquals(before, state.earthRevision());
            long origin = SectionKey.of(0, -1, -1);
            state.acceptSection(origin, tile.toBytes());
            state.acceptSection(origin, tile.toBytes());
            assertEquals(before + 1, state.earthRevision());
            tile.set(31, 31, 62, 0x112233);
            state.acceptSection(origin, tile.toBytes());
            assertEquals(62, state.observedHeight(-1, -1, 0));
            assertEquals(before + 2, state.earthRevision());
            state.acceptSection(origin, new SurfaceSection().toBytes());
            assertEquals(SurfaceSection.NO_HEIGHT, state.observedHeight(-1, -1, 0));
            assertEquals(before + 3, state.earthRevision());
            state.apply(43, List.of(), List.of());
            assertEquals(before + 4, state.earthRevision());
        } finally {
            state.clear();
        }
    }
}
