package com.terminaldetector.drmd.client.hud;

import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class LocalTerrainSectionsTest {
    @Test
    void allSampledCellsProjectBackToTheirOwnSignedCubicSection() {
        var origin = new BlockPos(-32769, 45064, -17);
        var pos = new BlockPos.Mutable();
        for (var plane : LocalTerrainSections.Plane.values()) {
            for (int v = 0; v < LocalTerrainSections.SIDE; v++) {
                for (int u = 0; u < LocalTerrainSections.SIDE; u++) {
                    LocalTerrainSections.samplePosition(plane, origin, u, v, pos);
                    assertEquals(v * LocalTerrainSections.SIDE + u, LocalTerrainSections.sampleIndex(plane,
                            pos.getX() - origin.getX(), pos.getY() - origin.getY(), pos.getZ() - origin.getZ()));
                }
            }
        }
        assertEquals(-1, LocalTerrainSections.sampleIndex(LocalTerrainSections.Plane.XZ, 0, 1, 0));
        assertEquals(-1, LocalTerrainSections.sampleIndex(LocalTerrainSections.Plane.XY, 0, 0, 1));
        assertEquals(-1, LocalTerrainSections.sampleIndex(LocalTerrainSections.Plane.ZY, -1, 0, 0));
    }
}
