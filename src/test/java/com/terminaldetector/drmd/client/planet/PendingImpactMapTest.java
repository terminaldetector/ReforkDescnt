package com.terminaldetector.drmd.client.planet;

import com.terminaldetector.drmd.world.store.SectionKey;
import com.terminaldetector.drmd.world.store.SurfaceSection;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class PendingImpactMapTest {
    @Test void everyPitchUsesTheSameSignedPointWithoutTintingItsNeighbour() {
        var impact = new PendingImpactMap(List.of(-1L));
        for (int level = 0; level <= SectionKey.MAX_LEVEL; level++) {
            int pitch = SectionKey.cellSize(level);
            assertNotEquals(0, impact.tint(-pitch, -pitch, level, 0));
            assertEquals(0, impact.tint(0, -pitch, level, 0));
            assertEquals(0, impact.tint(-pitch, 0, level, 0));
        }
        assertEquals(-1L, impact.nearest(400, -300));
    }

    @Test void projectionDoesNotManufactureGeometryAndObservedRepairsWinOverHistory() {
        var state = PlanetClientState.INSTANCE;
        state.clear();
        try {
            state.apply(17, List.of(0L), List.of(), List.of(0L));
            assertEquals(0, mesh().quads, "unsurveyed native column has no geometry");
            var tile = new SurfaceSection();
            tile.set(0, 0, 90, 0x778899);
            state.acceptSection(SectionKey.of(0, 0, 0), tile.toBytes());
            var before = mesh();
            assertEquals(1, before.quads);
            assertNotEquals(0xff778899, before.colours[0]);
            assertEquals(state.earthColour(0, 0), before.colours[0] & 0xffffff);
            long rev = state.earthRevision();
            state.apply(17, List.of(0L), List.of(), List.of(0L));
            assertEquals(rev, state.earthRevision());
            state.apply(17, List.of(0L), List.of(), List.of());
            assertEquals(rev + 1, state.earthRevision());
            assertEquals(PendingImpactMap.NONE, state.pendingImpacts().nearest(0, 0));
            var after = mesh();
            assertArrayEquals(before.positions, after.positions);
            assertEquals(0xff778899, after.colours[0]);
            assertEquals(0x778899, state.earthColour(0, 0));
            tile.set(0, 0, 76, 0x336633);
            state.acceptSection(SectionKey.of(0, 0, 0), tile.toBytes());
            var repaired = mesh();
            assertEquals(1, repaired.quads);
            assertEquals(76, repaired.positions[1] + 400);
            assertEquals(0xff336633, repaired.colours[0]);
        } finally {
            state.clear();
        }
    }

    private static PlanetSurfaceMesh mesh() {
        return PlanetSurfaceMesh.build(17, 0, 400, 0, 0, 350, Set.of(0L), List.of(), true);
    }
}
