package com.terminaldetector.drmd.world.geometry;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class HybridPickTest {
    @Test void warpedHitAlwaysSelectsOneContributorToTheActualCollisionVoxel() {
        for (long mask : new long[]{-1L,0x8011000ff0000043L,0xccccccccccccccccL}) {
            var neighbours = new ArrayList<>(Collections.nCopies(27, HybridMesh.Block.AIR));
            neighbours.set(13, new HybridMesh.Block(mask,true,false,true));
            var mesh = new HybridMesh(new HybridMesh.Neighbourhood(neighbours));
            var cells = mesh.collisionCells();
            var raster = HybridCellRaster.raster(cells);
            var owners = cells.stream().map(c -> HybridCellRaster.raster(List.of(c))).toList();
            assertFalse(raster.isEmpty());
            for (int i = raster.nextSetBit(0); i >= 0; i = raster.nextSetBit(i+13)) {
                double x = (i%32+.5)/16-.5, y = (i/1024+.5)/16-.5, z = ((i/32)%32+.5)/16-.5;
                long saved = HybridCellRaster.ownerAt(mesh,mask,x,y,z);
                assertEquals(1,Long.bitCount(saved & mask));
                assertTrue(owners.get(Long.bitCount(mask & (saved-1))).get(i));
            }
            assertEquals(0,HybridCellRaster.ownerAt(mesh,mask,-.4999,-.4999,-.4999));
            assertEquals(0,HybridCellRaster.ownerAt(mesh,mask,Double.NaN,.1,.1));
        }
    }
}
