package com.terminaldetector.drmd.world.geometry;

import com.terminaldetector.drmd.world.geometry.HybridMesh.Block;
import com.terminaldetector.drmd.world.geometry.HybridMesh.Neighbourhood;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TerrainHaloTest {
    private record Section(int x, int y, int z) {
        static Section of(int x, int y, int z) {
            return new Section(Math.floorDiv(x, 16), Math.floorDiv(y, 16), Math.floorDiv(z, 16));
        }
    }

    @Test void everySignedCornerUsesItsOwnSectionExactlyOnce() {
        for (int x : new int[]{-17, -16, -1, 0, 7, 15, 16})
            for (int y : new int[]{-255985, -1, 3, 0, 110592, 523279})
                for (int z : new int[]{-48, -33, -5, 15, 16}) {
                    Set<Section> queried = new HashSet<>();
                    var home = Section.of(x, y, z);
                    var halo = new TerrainHalo<>(x, y, z, home, (cx, cy, cz) -> {
                        var key = new Section(cx, cy, cz);
                        assertNotEquals(home, key);
                        assertTrue(queried.add(key));
                        return key;
                    });
                    Set<Section> expected = new HashSet<>();
                    for (int i=x-1; i<=x+1; i++) for (int j=y-1; j<=y+1; j++) for (int k=z-1; k<=z+1; k++) {
                        var section = Section.of(i, j, k);
                        expected.add(section);
                        assertEquals(section, halo.at(i, j, k));
                    }
                    expected.remove(home);
                    assertEquals(expected, queried);
                    assertEquals(!queried.isEmpty(), TerrainHalo.crosses(x,y,z));
                }
    }

    @Test void aMissingDiagonalIsRetriedOnTheVeryNextCapture() {
        var first = new TerrainHalo<>(-1, 110592, 16, "own", (x,y,z) -> null);
        assertNull(first.at(0,110591,15));
        var next = new TerrainHalo<>(-1, 110592, 16, "own", (x,y,z) -> "cut");
        assertEquals("cut", next.at(0,110591,15));
        assertEquals("own", next.at(-2,110593,17));
    }

    private static HybridMesh atSeam(long neighbourMask) {
        var solid = new Block(-1L,true,false,true);
        var cut = new Block(neighbourMask,true,false,true);
        var halo = new TerrainHalo<>(-1, 110600, 8, solid, (x,y,z) -> cut);
        var blocks = new ArrayList<Block>(27);
        for(int y=110599;y<=110601;y++) for(int z=7;z<=9;z++) for(int x=-2;x<=0;x++)
            blocks.add(y==110600 && z==8 && x>=-1 ? halo.at(x,y,z) : Block.AIR);
        return new HybridMesh(new Neighbourhood(blocks));
    }

    @Test void aMicroCutAcrossTheSeamChangesBothVisibleFacesAndThePhysicalPatch() {
        HybridMesh before = atSeam(-1L);
        HybridMesh cut = atSeam(-2L);
        assertNotEquals(before.faces(),cut.faces());
        assertNotEquals(HybridCellRaster.raster(before),HybridCellRaster.raster(cut));
        HybridMesh restored = atSeam(-1L);
        assertEquals(before.faces(),restored.faces());
        assertEquals(HybridCellRaster.raster(before),HybridCellRaster.raster(restored));
    }
}
