package com.terminaldetector.drmd.client.render.terrain;

import com.terminaldetector.drmd.world.geometry.HybridMesh.Point;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TerrainUvTest {
    @Test void allQuarterSitesMeetBothGrassEdgesWithoutRotatingTheTemplate() {
        for (int side = 2; side <= 5; side++) {
            var uv = TerrainUv.of(side, true);
            assertEquals(0, uv.uAxis);
            assertEquals(2, uv.vAxis);
            int dx = side == 4 ? -1 : side == 5 ? 1 : 0;
            int dz = side == 2 ? -1 : side == 3 ? 1 : 0;
            for (int i = 0; i <= 4; i++) {
                double x = dx == 0 ? i * .25 : dx > 0 ? 1 : 0;
                double z = dz == 0 ? i * .25 : dz > 0 ? 1 : 0;
                var upper = new Point(x, 1, z);
                var lower = new Point(x - dx, 1, z - dz);
                for (int j = 0; j <= 4; j++) {
                    double t = j * .25;
                    var p = new Point(x, 1 - t, z);
                    // The unfolded texture traverses from this block's top
                    // edge to the matching edge in the next block's frame.
                    assertEquals((1 - t) * TerrainUv.TOP.u(upper) + t * TerrainUv.TOP.u(lower), uv.u(p));
                    assertEquals((1 - t) * TerrainUv.TOP.v(upper) + t * TerrainUv.TOP.v(lower), uv.v(p));
                }
            }
        }
    }

    @Test void cliffsAndCarvedSidesKeepTheirOriginalTexturePlane() {
        var p = new Point(.25, .5, .75);
        for (int side = 0; side <= 5; side++) {
            var uv = TerrainUv.of(side, false);
            assertEquals(side < 4 ? .25 : .75, uv.u(p));
            assertEquals(side < 2 ? .75 : .5, uv.v(p));
            assertEquals(side < 4 ? 0 : 2, uv.uAxis);
            assertEquals(side < 2 ? 2 : 1, uv.vAxis);
        }
    }
}
